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
import { HttpClient } from '@angular/common/http';
import { Inject, Injectable } from '@angular/core';
import { Observable, of } from 'rxjs';
import { catchError, map, switchMap, tap } from 'rxjs/operators';

import { EnvironmentSettingsService } from './environment-settings.service';

import { Constants } from '../entities/Constants';
import { PortalSettings, portalSettingsPayload } from '../entities/portal/portalSettings';

export interface RootPreferenceResetResult {
  settings: PortalSettings;
  environmentRefreshed: boolean;
}

/**
 *  Portal Settings Service is used to return the settings for users that have the READ permission for settings at the org or env level
 *
 *  Use {@link PortalConfigurationService} to access settings open to all users.
 */
@Injectable({
  providedIn: 'root',
})
export class PortalSettingsService {
  static isReadonly(settings: PortalSettings, property: string): boolean {
    if (settings && settings.metadata && settings.metadata.readonly) {
      return settings.metadata.readonly.some(key => key === property);
    }
    return false;
  }

  constructor(
    private readonly http: HttpClient,
    @Inject(Constants) private readonly constants: Constants,
    private readonly environmentSettingsService: EnvironmentSettingsService,
  ) {}

  get(): Observable<PortalSettings> {
    return this.http.get<PortalSettings>(`${this.constants.env.baseURL}/settings`);
  }

  getByEnvironmentId(environmentId: string): Observable<PortalSettings> {
    return this.http.get<PortalSettings>(`${this.constants.org.baseURL}/environments/${environmentId}/settings`);
  }

  save(portalSettings: PortalSettings, defaultAtRoot?: boolean): Observable<PortalSettings> {
    return this.http
      .post<PortalSettings>(`${this.constants.env.baseURL}/settings`, portalSettingsPayload(portalSettings, defaultAtRoot))
      .pipe(
        tap(() => {
          this.environmentSettingsService.load().subscribe();
        }),
      );
  }

  saveByEnvironmentId(environmentId: string, portalSettings: PortalSettings): Observable<PortalSettings> {
    return this.http
      .post<PortalSettings>(`${this.constants.org.baseURL}/environments/${environmentId}/settings`, portalSettingsPayload(portalSettings))
      .pipe(
        tap(() => {
          this.environmentSettingsService.load().subscribe();
        }),
      );
  }

  resetPortalNextDefaultAtRoot(): Observable<RootPreferenceResetResult> {
    return this.http.post<PortalSettings>(`${this.constants.env.baseURL}/settings/portal-next/default-at-root/reset`, null).pipe(
      switchMap(settings =>
        this.environmentSettingsService.load().pipe(
          map(() => ({ settings, environmentRefreshed: true })),
          catchError(() => of({ settings, environmentRefreshed: false })),
        ),
      ),
    );
  }

  /**
   * Resets the environment-scoped branded senders so they fall back to the organization (or system) value, and
   * returns the refreshed settings. The backend deletes the environment-level override; sending an empty list via
   * {@link save} would instead persist an empty override that shadows the organization value.
   */
  resetBrandedSenders(): Observable<PortalSettings> {
    return this.http.post<PortalSettings>(`${this.constants.env.baseURL}/settings/email/branded-senders/reset`, null).pipe(
      tap(() => {
        this.environmentSettingsService.load().subscribe();
      }),
    );
  }
}
