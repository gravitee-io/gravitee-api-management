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
import { DOCUMENT } from '@angular/common';
import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { firstValueFrom, of, Subject, throwError } from 'rxjs';

import { AuthService } from './auth.service';
import { ConfigService } from './config.service';
import { IdentityProviderService } from './identity-provider.service';
import { SignInService } from './sign-in.service';
import { Configuration } from '../entities/configuration/configuration';
import { IdentityProvider } from '../entities/configuration/identity-provider';
import { IdentityProvidersResponse } from '../entities/configuration/identity-providers-response';
import { AppTestingModule, ConfigServiceStub, IdentityProviderServiceStub } from '../testing/app-testing.module';

const GOOGLE: IdentityProvider = { id: 'google', name: 'Google' };
const GITHUB: IdentityProvider = { id: 'github', name: 'GitHub' };

describe('SignInService', () => {
  let service: SignInService;
  let configService: ConfigServiceStub;
  let identityProviderService: IdentityProviderServiceStub;
  let authenticateSSO: jest.SpyInstance;
  let navigate: jest.SpyInstance;
  let httpTestingController: HttpTestingController;
  let reload: jest.Mock;

  const eligibleConfiguration: Configuration = {
    portalNext: { skipLoginWithSingleIdp: { enabled: true } },
    authentication: { localLogin: { enabled: false } },
    portal: { userCreation: { enabled: false } },
  };

  beforeEach(() => {
    reload = jest.fn();
    TestBed.configureTestingModule({
      imports: [AppTestingModule],
      providers: [SignInService, { provide: DOCUMENT, useValue: { location: { reload } } }],
    });
    service = TestBed.inject(SignInService);
    configService = TestBed.inject(ConfigService) as unknown as ConfigServiceStub;
    identityProviderService = TestBed.inject(IdentityProviderService) as unknown as IdentityProviderServiceStub;
    authenticateSSO = jest.spyOn(TestBed.inject(AuthService), 'authenticateSSO').mockReturnValue();
    navigate = jest.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    httpTestingController = TestBed.inject(HttpTestingController);

    configService.configuration = eligibleConfiguration;
    identityProviderService.providers = [GOOGLE];
  });

  afterEach(() => {
    httpTestingController.verify();
    sessionStorage.clear();
  });

  describe('when every condition holds', () => {
    it('should start SSO with the only provider instead of opening the login page', () => {
      service.signIn();

      expect(authenticateSSO).toHaveBeenCalledWith(GOOGLE, '');
      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('when a condition does not hold', () => {
    it.each([
      ['the setting is off', { ...eligibleConfiguration, portalNext: { skipLoginWithSingleIdp: { enabled: false } } }],
      ['the setting is missing', { ...eligibleConfiguration, portalNext: {} }],
      ['the portal next configuration is missing', { ...eligibleConfiguration, portalNext: undefined }],
      ['the login form is on', { ...eligibleConfiguration, authentication: { localLogin: { enabled: true } } }],
      ['the login form flag is missing', { ...eligibleConfiguration, authentication: { localLogin: {} } }],
      ['the authentication configuration is missing', { ...eligibleConfiguration, authentication: undefined }],
      ['registration is on', { ...eligibleConfiguration, portal: { userCreation: { enabled: true } } }],
      ['the registration flag is missing', { ...eligibleConfiguration, portal: { userCreation: {} } }],
      ['the portal configuration is missing', { ...eligibleConfiguration, portal: undefined }],
    ])('should open the login page when %s', (_, configuration: Configuration) => {
      configService.configuration = configuration;

      service.signIn();

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledWith(['/log-in']);
    });

    it.each([
      ['there is no provider', []],
      ['there are several providers', [GOOGLE, GITHUB]],
    ])('should open the login page when %s', (_, providers: IdentityProvider[]) => {
      identityProviderService.providers = providers;

      service.signIn();

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledWith(['/log-in']);
    });
  });

  describe('counting the providers', () => {
    it('should use the full count, not the size of the first page', () => {
      identityProviderService.providers = [GOOGLE];
      identityProviderService.total = 2;

      service.signIn();

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledWith(['/log-in']);
    });

    it('should open the login page when the count is missing', () => {
      jest.spyOn(identityProviderService, 'getPortalIdentityProviders').mockReturnValue(of({ data: [GOOGLE] }));

      service.signIn();

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledWith(['/log-in']);
    });
  });

  describe('when the provider list cannot be read', () => {
    it('should open the login page', () => {
      jest.spyOn(identityProviderService, 'getPortalIdentityProviders').mockReturnValue(throwError(() => new Error('nope')));

      service.signIn();

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledWith(['/log-in']);
    });
  });

  describe('forced login', () => {
    it('should start SSO with the only provider', async () => {
      const hasStarted = await firstValueFrom(service.startAutomaticRedirect('/catalog'));

      expect(authenticateSSO).toHaveBeenCalledWith(GOOGLE, '/catalog');
      expect(hasStarted).toBe(true);
    });

    it.each([
      ['the setting is off', { ...eligibleConfiguration, portalNext: { skipLoginWithSingleIdp: { enabled: false } } }],
      ['the login form is on', { ...eligibleConfiguration, authentication: { localLogin: { enabled: true } } }],
      ['registration is on', { ...eligibleConfiguration, portal: { userCreation: { enabled: true } } }],
    ])('should not start SSO when %s', async (_, configuration: Configuration) => {
      configService.configuration = configuration;

      const hasStarted = await firstValueFrom(service.startAutomaticRedirect('/catalog'));

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(hasStarted).toBe(false);
    });

    it.each([
      ['there is no provider', []],
      ['there are several providers', [GOOGLE, GITHUB]],
    ])('should not start SSO when %s', async (_, providers: IdentityProvider[]) => {
      identityProviderService.providers = providers;

      const hasStarted = await firstValueFrom(service.startAutomaticRedirect('/catalog'));

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(hasStarted).toBe(false);
    });

    it('should not start SSO when the provider list cannot be read', async () => {
      jest.spyOn(identityProviderService, 'getPortalIdentityProviders').mockReturnValue(throwError(() => new Error('nope')));

      const hasStarted = await firstValueFrom(service.startAutomaticRedirect('/catalog'));

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(hasStarted).toBe(false);
    });

    it('should start the sign-in once when the guard runs for several route levels', () => {
      const providers = new Subject<IdentityProvidersResponse>();
      const fetchProviders = jest.spyOn(identityProviderService, 'getPortalIdentityProviders').mockReturnValue(providers);
      const answers: boolean[] = [];

      service.startAutomaticRedirect('/catalog').subscribe(answer => answers.push(answer));
      service.startAutomaticRedirect('/catalog').subscribe(answer => answers.push(answer));
      providers.next({ data: [GOOGLE], metadata: { pagination: { total: 1 } } });

      expect(fetchProviders).toHaveBeenCalledTimes(1);
      expect(authenticateSSO).toHaveBeenCalledTimes(1);
      expect(answers).toEqual([true, true]);
    });

    it('should not start SSO a second time when the visitor comes back still anonymous', async () => {
      await firstValueFrom(service.startAutomaticRedirect('/catalog'));
      authenticateSSO.mockClear();

      const hasStarted = await firstValueFrom(service.startAutomaticRedirect('/catalog'));

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(hasStarted).toBe(false);
    });

    it('should not start SSO after the visitor has logged out', async () => {
      service.blockAutomaticRedirect();

      const hasStarted = await firstValueFrom(service.startAutomaticRedirect('/catalog'));

      expect(authenticateSSO).not.toHaveBeenCalled();
      expect(hasStarted).toBe(false);
    });

    it('should start SSO again once the visitor has signed in', async () => {
      await firstValueFrom(service.startAutomaticRedirect('/catalog'));
      authenticateSSO.mockClear();
      service.allowAutomaticRedirect();

      const hasStarted = await firstValueFrom(service.startAutomaticRedirect('/catalog'));

      expect(authenticateSSO).toHaveBeenCalledWith(GOOGLE, '/catalog');
      expect(hasStarted).toBe(true);
    });
  });

  describe('a page restored from the back-forward cache', () => {
    const restorePage = (persisted: boolean) => {
      const event = new Event('pageshow');
      Object.defineProperty(event, 'persisted', { value: persisted });
      window.dispatchEvent(event);
    };

    it('should reload when it was frozen while leaving for the provider', () => {
      service.startAutomaticRedirect('/catalog').subscribe();

      restorePage(true);

      expect(reload).toHaveBeenCalled();
    });

    it('should not reload when no sign-in was started on it', () => {
      restorePage(true);

      expect(reload).not.toHaveBeenCalled();
    });

    it('should not reload when the provider list could not be read', () => {
      jest.spyOn(identityProviderService, 'getPortalIdentityProviders').mockReturnValue(throwError(() => new Error('nope')));
      service.startAutomaticRedirect('/catalog').subscribe();

      restorePage(true);

      expect(reload).not.toHaveBeenCalled();
    });

    it('should not reload when the page was loaded rather than restored', () => {
      service.startAutomaticRedirect('/catalog').subscribe();

      restorePage(false);

      expect(reload).not.toHaveBeenCalled();
    });
  });

  describe('repeated clicks', () => {
    it('should start the sign-in only once while it is in progress', () => {
      const providers = new Subject<IdentityProvidersResponse>();
      const getPortalIdentityProviders = jest.spyOn(identityProviderService, 'getPortalIdentityProviders').mockReturnValue(providers);

      service.signIn();
      service.signIn();
      providers.next({ data: [GOOGLE], metadata: { pagination: { total: 1 } } });
      providers.complete();

      expect(getPortalIdentityProviders).toHaveBeenCalledTimes(1);
      expect(authenticateSSO).toHaveBeenCalledTimes(1);
    });

    it('should accept a new sign-in when starting SSO throws', () => {
      authenticateSSO.mockImplementationOnce(() => {
        throw new Error('provider misconfigured');
      });

      service.signIn();
      service.signIn();

      expect(authenticateSSO).toHaveBeenCalledTimes(2);
    });

    it('should accept a new sign-in once the previous attempt has finished', () => {
      service.signIn();
      service.signIn();

      expect(authenticateSSO).toHaveBeenCalledTimes(2);
    });
  });
});
