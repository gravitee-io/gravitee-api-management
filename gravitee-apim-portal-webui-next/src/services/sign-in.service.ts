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
import { DestroyRef, inject, Injectable } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { catchError, EMPTY, exhaustMap, filter, fromEvent, map, Observable, of, shareReplay, Subject, tap } from 'rxjs';

import { AuthService } from './auth.service';
import { ConfigService } from './config.service';
import { IdentityProviderService } from './identity-provider.service';
import { IdentityProvider } from '../entities/configuration/identity-provider';
import { IdentityProvidersResponse } from '../entities/configuration/identity-providers-response';

const LOG_IN_ROUTE = '/log-in';
const AUTOMATIC_REDIRECT_BLOCKED = 'automatic-redirect-blocked';

@Injectable({
  providedIn: 'root',
})
export class SignInService {
  private readonly authService = inject(AuthService);
  private readonly configService = inject(ConfigService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);
  private readonly identityProviderService = inject(IdentityProviderService);
  private readonly router = inject(Router);

  private readonly signInRequested$ = new Subject<void>();

  // The guard runs once per activated route level, so invocations in one document share the first result.
  private automaticRedirect$?: Observable<boolean>;

  private hasPendingProviderRedirect = false;

  // A page frozen on its way to the provider returns from the back-forward cache unrendered; only a reload finishes it.
  private readonly restoreFrozenPage = fromEvent<PageTransitionEvent>(window, 'pageshow')
    .pipe(
      filter(event => event.persisted && this.hasPendingProviderRedirect),
      takeUntilDestroyed(this.destroyRef),
    )
    .subscribe(() => this.document.location.reload());

  private readonly signInEffect = this.signInRequested$
    .pipe(
      exhaustMap(() =>
        this.identityProviderService.getPortalIdentityProviders().pipe(
          tap(response => this.startSignIn(response)),
          catchError(() => {
            this.openLogInPage();
            return EMPTY;
          }),
        ),
      ),
      takeUntilDestroyed(this.destroyRef),
    )
    .subscribe();

  signIn(): void {
    if (!this.isShortcutConfigured()) {
      this.openLogInPage();
      return;
    }
    this.signInRequested$.next();
  }

  /**
   * Sends a visitor the portal forced to authenticate to the only identity provider. Answers whether the
   * browser is now leaving, so the caller can open the login page when it is not.
   */
  startAutomaticRedirect(redirectUrl: string): Observable<boolean> {
    if (this.isAutomaticRedirectBlocked() || !this.isShortcutConfigured()) {
      return of(false);
    }
    this.automaticRedirect$ ??= this.identityProviderService.getPortalIdentityProviders().pipe(
      map(response => this.redirectToOnlyProvider(response, redirectUrl)),
      catchError(() => of(false)),
      shareReplay(1),
    );
    return this.automaticRedirect$;
  }

  blockAutomaticRedirect(): void {
    sessionStorage.setItem(AUTOMATIC_REDIRECT_BLOCKED, 'true');
  }

  allowAutomaticRedirect(): void {
    sessionStorage.removeItem(AUTOMATIC_REDIRECT_BLOCKED);
    this.automaticRedirect$ = undefined;
  }

  private redirectToOnlyProvider(response: IdentityProvidersResponse, redirectUrl: string): boolean {
    const onlyProvider = this.findOnlyProvider(response);
    if (!onlyProvider) {
      return false;
    }
    this.blockAutomaticRedirect();
    this.hasPendingProviderRedirect = true;
    this.authService.authenticateSSO(onlyProvider, redirectUrl);
    return true;
  }

  private isAutomaticRedirectBlocked(): boolean {
    return sessionStorage.getItem(AUTOMATIC_REDIRECT_BLOCKED) !== null;
  }

  private startSignIn(response: IdentityProvidersResponse): void {
    const onlyProvider = this.findOnlyProvider(response);
    if (onlyProvider) {
      this.authService.authenticateSSO(onlyProvider, '');
      return;
    }
    this.openLogInPage();
  }

  private isShortcutConfigured(): boolean {
    const configuration = this.configService.configuration;
    return (
      configuration.portalNext?.skipLoginWithSingleIdp?.enabled === true &&
      configuration.authentication?.localLogin?.enabled === false &&
      configuration.portal?.userCreation?.enabled === false
    );
  }

  private findOnlyProvider(response: IdentityProvidersResponse): IdentityProvider | undefined {
    return response.metadata?.pagination?.total === 1 ? response.data?.[0] : undefined;
  }

  private openLogInPage(): void {
    this.router.navigate([LOG_IN_ROUTE]);
  }
}
