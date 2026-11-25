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
import { DestroyRef, inject, Injectable } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { catchError, EMPTY, exhaustMap, Subject, tap } from 'rxjs';

import { AuthService } from './auth.service';
import { ConfigService } from './config.service';
import { IdentityProviderService } from './identity-provider.service';
import { IdentityProvider } from '../entities/configuration/identity-provider';
import { IdentityProvidersResponse } from '../entities/configuration/identity-providers-response';

const LOG_IN_ROUTE = '/log-in';

@Injectable({
  providedIn: 'root',
})
export class SignInService {
  private readonly authService = inject(AuthService);
  private readonly configService = inject(ConfigService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly identityProviderService = inject(IdentityProviderService);
  private readonly router = inject(Router);

  private readonly signInRequested$ = new Subject<void>();

  // exhaustMap drops requests while a sign-in is already on its way to the provider.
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
      configuration.authentication?.localLogin?.enabled !== true &&
      configuration.portal?.userCreation?.enabled !== true
    );
  }

  private findOnlyProvider(response: IdentityProvidersResponse): IdentityProvider | undefined {
    return response.metadata?.pagination?.total === 1 ? response.data?.[0] : undefined;
  }

  private openLogInPage(): void {
    this.router.navigate([LOG_IN_ROUTE]);
  }
}
