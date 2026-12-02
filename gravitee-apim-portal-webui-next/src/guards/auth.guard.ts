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
import { inject } from '@angular/core';
import { CanActivateFn, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { OAuthService } from 'angular-oauth2-oidc';
import { isEmpty } from 'lodash';
import { NEVER, of, switchMap } from 'rxjs';

import { ConfigService } from '../services/config.service';
import { CurrentUserService } from '../services/current-user.service';
import { SignInService } from '../services/sign-in.service';

// Answering would let the router act behind a browser that is already leaving for the provider.
const LEAVING_FOR_PROVIDER = NEVER;

export const authGuard: CanActivateFn = (route, state) => {
  return checkUserAuthenticated() || forceLogin(state);
};

function checkUserAuthenticated() {
  if (inject(CurrentUserService).isAuthenticated()) {
    inject(SignInService).allowAutomaticRedirect();
    const redirectPath = getOAuthRedirectPath();
    return isEmpty(redirectPath) || inject(Router).parseUrl(redirectPath);
  }
  return false;
}

function getOAuthRedirectPath() {
  const oAuthService = inject(OAuthService);
  const redirectPath = decodeURIComponent(oAuthService.state ?? '');
  oAuthService.state = '';
  return redirectPath;
}

function forceLogin(state: RouterStateSnapshot) {
  if (!isForceLoginEnabled() || isRouteAnonymous(state.url)) {
    return true;
  }
  const router = inject(Router);
  return inject(SignInService)
    .startAutomaticRedirect(state.url)
    .pipe(switchMap(hasStarted => (hasStarted ? LEAVING_FOR_PROVIDER : of(openLogInPage(router, state.url)))));
}

function openLogInPage(router: Router, redirectUrl: string): UrlTree {
  return router.createUrlTree(['/log-in'], { queryParams: { redirectUrl } });
}

function isForceLoginEnabled(): boolean {
  return inject(ConfigService).configuration.authentication?.forceLogin?.enabled ?? false;
}

function isRouteAnonymous(url: string): boolean {
  return url.startsWith('/log-in') || url.startsWith('/sign-up') || url.startsWith('/log-in/reset-password');
}
