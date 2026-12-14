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
import { LocationStrategy } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, Injector, inject } from '@angular/core';
import { OAuthService } from 'angular-oauth2-oidc';
import { Router } from '@angular/router';

import { AuthenticationService, IdentityProvider, PortalService } from '../../../projects/portal-webclient-sdk/src/lib';

import { CurrentUserService } from './current-user.service';
import { loginRedirect } from './login-redirect';
import { NotificationService } from './notification.service';
import { ConfigurationService } from './configuration.service';

interface CodeExchangeFailure {
  provider: string;
  error: string;
}

const describeCodeExchangeError = (response: HttpErrorResponse): string => {
  const code = response.error?.error;
  if (!code) {
    return `${response.status} ${response.statusText}`;
  }
  const hint = response.error?.hint;
  return hint ? `${code} - ${hint}` : code;
};

// The notification banner renders its message through [innerHtml], and APIM relays the identity provider's error code as is.
const escapeHtml = (text: string): string =>
  text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');

@Injectable({
  providedIn: 'root',
})
export class AuthService {
  private configurationService = inject(ConfigurationService);
  private oauthService = inject(OAuthService);
  private currentUserService = inject(CurrentUserService);
  private notificationService = inject(NotificationService);
  private injector = inject(Injector);
  private locationStrategy = inject(LocationStrategy);

  private authenticationService: AuthenticationService;
  private portalService: PortalService;
  private router: Router;
  private codeExchangeFailure: CodeExchangeFailure | undefined;

  load() {
    // lazy injection to wait for base path injection and router init
    this.authenticationService = this.injector.get(AuthenticationService);
    this.portalService = this.injector.get(PortalService);
    this.router = this.injector.get(Router);
    if (!this.getProviderId()) {
      return Promise.resolve(true);
    }
    return this._fetchProviderAndConfigure()
      .then(identityProvider =>
        this.oauthService
          .tryLoginCodeFlow({
            // 📝 The clear of the hash doesn't work correctly and keeps a piece of string which distorts angular routing and
            // displays a 404. Disabling it solves the problem and the clear will be done with an angular internal redirection.
            preventClearHashAfterLogin: true,
          })
          .catch(error => {
            if (error instanceof HttpErrorResponse) {
              this.codeExchangeFailure = {
                provider: escapeHtml(identityProvider?.name ?? this.getProviderId()),
                error: escapeHtml(describeCodeExchangeError(error)),
              };
            }
          }),
      )
      .then(() => true);
  }

  // Read once by the sign-in page: load() runs before the first navigation, which would reset a notification raised there.
  // A failure is only recorded when the URL carries an authorization code, and only the sign-in page starts the code
  // flow (authenticate()) with its own URL as redirect URI, so the sign-in page is the first page shown after one.
  consumeCodeExchangeFailure(): CodeExchangeFailure | undefined {
    const failure = this.codeExchangeFailure;
    this.codeExchangeFailure = undefined;
    return failure;
  }

  login(username: string, password: string, redirectUrl = ''): Promise<boolean> {
    return new Promise(resolve => {
      const authorization: string = 'Basic ' + this.encode(`${username}:${password}`);
      return this.authenticationService.login({ authorization }).subscribe(
        () => {
          this.currentUserService.load().then(() => {
            this.router.navigateByUrl(loginRedirect(redirectUrl));
          });
        },
        () => {
          this.notificationService.error('login.notification.error');
          resolve(false);
        },
        () => resolve(true),
      );
    });
  }

  encode = str => {
    // first we use encodeURIComponent to get percent-encoded UTF-8,
    // then we convert the percent encodings into raw bytes which
    // can be fed into btoa.
    return btoa(
      encodeURIComponent(str).replace(/%([0-9A-F]{2})/g, function toSolidBytes(match, p1) {
        return String.fromCharCode(Number('0x' + p1));
      }),
    );
  };

  authenticate(provider, redirectUrl: string) {
    if (provider) {
      this.storeProviderId(provider.id);
      this._configure(provider);
      // 📝 Save `redirectUrl` into OAuth state to retrieve it after redirect
      this.oauthService.initCodeFlow(redirectUrl ? loginRedirect(redirectUrl) : '');
    }
  }

  logout(): Promise<boolean> {
    return new Promise(resolve => {
      if (this.getProviderId()) {
        this._fetchProviderAndConfigure().finally(() => {
          this._logout(resolve);
        });
      } else {
        this._logout(resolve);
      }
    });
  }

  private _logout(resolve) {
    this.authenticationService
      .logout()
      .toPromise()
      .then(() => {
        this.currentUserService.revokeUser();
        if (this.getProviderId()) {
          this._idpEndSessionLogout();
          this.removeProviderId();
        }
        this.router.navigate(['']);
      })
      .catch(() => resolve(false))
      .finally(() => resolve(true));
  }

  private _idpEndSessionLogout(): void {
    const clientId = this.oauthService.clientId;
    const idTokenExposed = this.configurationService.get('authentication.exposeIdToken.enabled', true) !== false;
    if (!idTokenExposed && clientId) {
      this.oauthService.logOut({ client_id: clientId });
      return;
    }
    this.oauthService.logOut();
  }

  private _configure(provider) {
    const redirectUri = new URL(this.locationStrategy.prepareExternalUrl('user/login'), window.location.origin).href;
    const postLogoutRedirectUri =
      window.location.pathname === this.locationStrategy.prepareExternalUrl('user/logout')
        ? new URL(this.locationStrategy.prepareExternalUrl(''), window.location.origin).href
        : window.location.origin + window.location.pathname;
    this.oauthService.configure({
      clientId: provider.client_id,
      loginUrl: provider.authorizationEndpoint,
      tokenEndpoint: this.configurationService.get('baseURL') + '/auth/oauth2/' + provider.id,
      requireHttps: false,
      issuer: provider.tokenIntrospectionEndpoint,
      logoutUrl: provider.userLogoutEndpoint,
      postLogoutRedirectUri,
      scope: provider.scopes.join(' '),
      responseType: 'code',
      redirectUri,
      /*
       added because with our current OIDC configuration, we don't know the real issuer.
       For example, with keycloak, the issuer is "https://[host]:[port]/auth/realms/[realm_id].
       But in our configuration, we only have these endpoints:
        - https://[host]:[port]/auth/realms/[realm_id]/protocol/openid-connect/token
        - https://[host]:[port]/auth/realms/[realm_id]/protocol/openid-connect/token/introspect
        - https://[host]:[port]/auth/realms/[realm_id]/protocol/openid-connect/auth
        - https://[host]:[port]/auth/realms/[realm_id]/protocol/openid-connect/userinfo
        - https://[host]:[port]/auth/realms/[realm_id]/protocol/openid-connect/logout
       */
      skipIssuerCheck: true,
    });
  }

  private _fetchProviderAndConfigure(): Promise<IdentityProvider | undefined> {
    return new Promise<IdentityProvider | undefined>(resolve => {
      this.portalService
        .getPortalIdentityProvider({ identityProviderId: this.getProviderId() })
        .toPromise()
        .then(
          identityProvider => {
            if (identityProvider) {
              this._configure(identityProvider);
            }
            resolve(identityProvider);
          },
          () => resolve(undefined),
        );
    });
  }

  removeProviderId() {
    localStorage.removeItem('user-provider-id');
  }

  storeProviderId(providerId) {
    localStorage.setItem('user-provider-id', providerId);
  }

  getProviderId(): string {
    return localStorage.getItem('user-provider-id');
  }
}
