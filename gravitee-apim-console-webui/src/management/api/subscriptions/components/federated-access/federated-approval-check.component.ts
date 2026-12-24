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

import { COULD_NOT_BE_LOADED } from './federated-access';

import { Subscription } from '../../../../../entities/management-api-v2';

/** What to check on the brokers before approving a pending mTLS subscription, and why an approval or a recreation is on hold. */
@Component({
  selector: 'federated-approval-check',
  templateUrl: './federated-approval-check.component.html',
  imports: [DatePipe, GioBannerModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FederatedApprovalCheckComponent {
  subscription = input.required<Subscription>();

  protected readonly couldNotBeLoaded = COULD_NOT_BE_LOADED;
  protected isPendingMtls = computed(() => {
    const { status, plan } = this.subscription();
    return status === 'PENDING' && plan?.security?.type === 'MTLS';
  });
  /** What waits: the approval of a pending subscription, or the recreation of the access of an accepted one. */
  protected heldAction = computed(() =>
    this.isPendingMtls() ? 'approval' : this.subscription().status === 'ACCEPTED' ? 'recreation' : undefined,
  );
  protected holdUnavailable = computed(() => this.subscription().unavailableFacts?.includes('APPROVAL_HOLD'));
}
