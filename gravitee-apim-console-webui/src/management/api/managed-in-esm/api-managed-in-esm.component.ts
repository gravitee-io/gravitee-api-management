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
import { Component } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { RouterModule } from '@angular/router';
import { GioBannerModule } from '@gravitee/ui-particles-angular';

/**
 * Where the classic Console sends an MQTT API opened by its URL: MQTT APIs are managed in Event Stream Management only.
 */
@Component({
  selector: 'api-managed-in-esm',
  template: `
    <gio-banner-info data-testid="api-managed-in-esm">
      Managed in Event Stream Management
      <span gioBannerBody>This MQTT API can only be viewed and edited in Event Stream Management.</span>
      <div gioBannerAction>
        <a mat-stroked-button routerLink="../.." data-testid="api-managed-in-esm-back">Back to APIs</a>
      </div>
    </gio-banner-info>
  `,
  styleUrls: ['./api-managed-in-esm.component.scss'],
  imports: [GioBannerModule, MatButtonModule, RouterModule],
})
export class ApiManagedInEsmComponent {}
