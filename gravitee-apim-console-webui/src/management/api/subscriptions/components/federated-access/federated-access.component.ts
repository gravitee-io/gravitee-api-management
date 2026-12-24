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
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GioBannerModule } from '@gravitee/ui-particles-angular';

import { COULD_NOT_BE_LOADED, federatedAccessFlags, providerAccessLabel, providerAccessStatusLabel } from './federated-access';

import { Subscription } from '../../../../../entities/management-api-v2';

@Component({
  selector: 'federated-access',
  templateUrl: './federated-access.component.html',
  imports: [DatePipe, GioBannerModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FederatedAccessComponent {
  subscription = input.required<Subscription>();

  protected readonly couldNotBeLoaded = COULD_NOT_BE_LOADED;
  protected flags = computed(() => federatedAccessFlags(this.subscription()));
  protected statusLabel = computed(() => providerAccessLabel(this.subscription()));
  protected lastKnownLabel = computed(() => {
    const access = this.subscription().providerAccess;
    return access?.status === 'UNKNOWN' && access.lastKnownStatus && access.lastKnownStatus !== 'UNKNOWN'
      ? providerAccessStatusLabel(access.lastKnownStatus)
      : undefined;
  });
  protected isMtls = computed(() => this.subscription().plan?.security?.type === 'MTLS');
  protected accessUnavailable = computed(() => this.subscription().unavailableFacts?.includes('PROVIDER_ACCESS'));
  protected certificatesUnavailable = computed(() => this.subscription().unavailableFacts?.includes('FEDERATED_CERTIFICATES'));
}
