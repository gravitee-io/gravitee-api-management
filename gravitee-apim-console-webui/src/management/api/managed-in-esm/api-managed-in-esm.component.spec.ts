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
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { Router, RouterOutlet, provideRouter } from '@angular/router';

import { ApiManagedInEsmComponent } from './api-managed-in-esm.component';

import { ApisGuard } from '../apis.guard';
import { GioPermissionService } from '../../../shared/components/gio-permission/gio-permission.service';
import { NewtAIService } from '../../../services-ngx/newtai.service';

@Component({ template: '' })
class BlankComponent {}

@Component({ template: '<router-outlet></router-outlet>', imports: [RouterOutlet] })
class RootComponent {}

describe('ApiManagedInEsmComponent', () => {
  const clearApiPermissions = jest.fn();
  const removeToContext = jest.fn();
  let router: Router;

  beforeEach(() => {
    clearApiPermissions.mockClear();
    removeToContext.mockClear();
    TestBed.configureTestingModule({
      providers: [
        // the banner's icon is fetched through HttpClient
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: GioPermissionService, useValue: { clearApiPermissions } },
        { provide: NewtAIService, useValue: { removeToContext } },
        provideRouter([
          {
            path: ':envHrid',
            children: [
              {
                path: 'apis',
                children: [
                  { path: '', component: BlankComponent },
                  { path: 'managed-in-esm/:apiId', component: ApiManagedInEsmComponent, canActivate: [ApisGuard.clearApiContext] },
                ],
              },
            ],
          },
        ]),
      ],
    });
    router = TestBed.inject(Router);
  });

  it('clears the API context and links back to the API list of the environment', fakeAsync(() => {
    const fixture = TestBed.createComponent(RootComponent);
    router.navigateByUrl('/DEFAULT/apis/managed-in-esm/api-1');
    tick();
    fixture.detectChanges();

    const page: HTMLElement = fixture.nativeElement.querySelector('[data-testid="api-managed-in-esm"]');
    expect(page.textContent).toContain('Managed in Event Stream Management');
    expect(fixture.nativeElement.querySelector('[data-testid="api-managed-in-esm-back"]').getAttribute('href')).toEqual('/DEFAULT/apis');
    expect(removeToContext).toHaveBeenCalledWith('apiId');
    expect(clearApiPermissions).toHaveBeenCalled();
  }));
});
