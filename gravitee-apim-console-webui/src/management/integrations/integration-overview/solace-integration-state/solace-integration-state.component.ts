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
import { DatePipe, formatDate, NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, DestroyRef, inject, input, LOCALE_ID, output, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { RouterLink } from '@angular/router';
import { GioBannerModule, GioConfirmDialogComponent, GioConfirmDialogData } from '@gravitee/ui-particles-angular';
import { escape } from 'lodash';
import moment from 'moment';
import { EMPTY, merge, Observable, of, Subject } from 'rxjs';
import { catchError, filter, finalize, map, switchMap, tap } from 'rxjs/operators';

import {
  DeclareSelfHostedDialogComponent,
  DeclareSelfHostedDialogData,
} from './declare-self-hosted-dialog/declare-self-hosted-dialog.component';

import { PlanSecurityType } from '../../../../entities/management-api-v2';
import { IntegrationsService } from '../../../../services-ngx/integrations.service';
import { SnackBarService } from '../../../../services-ngx/snack-bar.service';
import { GioPermissionService } from '../../../../shared/components/gio-permission/gio-permission.service';
import { GioRoleService } from '../../../../shared/components/gio-role/gio-role.service';
import {
  COULD_NOT_BE_LOADED,
  deletionErrorMessage,
  isAnswerLost,
  providerAccessStatusLabel,
} from '../../../api/subscriptions/components/federated-access/federated-access';
import {
  ApiIntegration,
  BrokerRead,
  CnReservationRelease,
  IntegrationAgentState,
  IntegrationHealth,
  IntegrationHealthFact,
  StuckCount,
} from '../../integrations.model';

const PLAN_TYPE_LABELS: Record<PlanSecurityType, string> = {
  KEY_LESS: 'Keyless',
  API_KEY: 'API Key',
  OAUTH2: 'OAuth2',
  JWT: 'JWT',
  MTLS: 'mTLS',
};

const HOLD_LABELS: Record<IntegrationAgentState['holdReason'], string> = {
  ORGANIZATION_UNREADABLE: 'Organization unreadable',
  ORGANIZATION_MISMATCH: 'Organization mismatch',
};

const age = (date: string): string => moment.duration(moment().diff(date)).humanize();

/** What is held, missing or late on a Solace integration. The integration and its health are two reads: one can fail alone. */
@Component({
  selector: 'solace-integration-state',
  templateUrl: './solace-integration-state.component.html',
  styleUrls: ['./solace-integration-state.component.scss'],
  imports: [DatePipe, GioBannerModule, MatButtonModule, MatCardModule, NgTemplateOutlet, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SolaceIntegrationStateComponent {
  private readonly integrationsService = inject(IntegrationsService);
  private readonly matDialog = inject(MatDialog);
  private readonly snackBarService = inject(SnackBarService);
  private readonly permissionService = inject(GioPermissionService);
  private readonly roleService = inject(GioRoleService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly locale = inject(LOCALE_ID);

  integrationId = input.required<string>();
  /** Absent when it could not be read. */
  integration = input<ApiIntegration>();
  /** The integration has to be read again. */
  changed = output<void>();

  protected readonly couldNotBeLoaded = COULD_NOT_BE_LOADED;
  protected readonly age = age;

  // ponytail: the current user's roles do not say of which environment they are, so an admin of another one who can update
  // these integrations sees the action too. The API refuses it; filter by environment once /user returns it.
  protected readonly canAdminister =
    this.permissionService.hasAnyMatching(['environment-integration-u']) &&
    this.roleService.hasAnyMatching([
      { scope: 'ENVIRONMENT', name: 'ADMIN' },
      { scope: 'ORGANIZATION', name: 'ADMIN' },
    ]);
  private readonly actionSent = signal(false);
  private readonly readingAgain = signal(false);
  private readonly readAgain$ = new Subject<void>();
  /** No other release or dismissal is offered until this one is refused, cancelled, or the state is read again. */
  protected readonly acting = computed(() => this.actionSent() || this.readingAgain());
  /** The last action, when its answer was lost. */
  protected readonly resultUnknown = signal<'release' | 'dismissal'>(undefined);

  protected readonly savingDeclaration = signal(false);

  private readonly ingesting = computed(() => !!this.integration()?.pendingJob);
  // The integration is read every second during an ingestion: the health is read at first, then when the ingestion ends
  private readonly healthRead = toSignal<{ health?: IntegrationHealth; failed?: boolean }>(
    merge(toObservable(this.ingesting).pipe(filter((ingesting, index) => index === 0 || !ingesting)), this.readAgain$).pipe(
      switchMap(() =>
        this.integrationsService.getIntegrationHealth(this.integrationId()).pipe(
          map(health => ({ health })),
          catchError(() => of({ failed: true })),
        ),
      ),
      tap(() => this.readingAgain.set(false)),
    ),
  );
  protected readonly health = computed(() => this.healthRead()?.health);
  /** What to show instead of the health: it is being read, or its read failed. */
  protected readonly healthGap = computed(() => {
    if (this.health()) {
      return undefined;
    }
    return this.healthRead() ? COULD_NOT_BE_LOADED : 'Loading…';
  });
  // Another provider has no health: without the integration, only a health tells that this one is Solace
  protected readonly visible = computed(() => !!this.integration() || !!this.health());

  protected readonly state = computed<IntegrationAgentState>(() => this.integration()?.agentState ?? {});
  protected readonly mtls = computed(() => {
    if (!this.integration()) {
      return COULD_NOT_BE_LOADED;
    }
    const supported = this.state().mtlsSupported;
    if (supported == null) {
      return 'Not reported by the agent';
    }
    return supported ? 'Supported' : 'Not supported';
  });
  protected readonly agentProblems = computed(() => {
    const state = this.state();
    return [
      state.holdMessage ?? HOLD_LABELS[state.holdReason],
      state.agentUpgradeRequired && 'Agent upgrade required: this agent does not report which Solace access belongs to a subscription',
      state.agentDowngraded && 'Agent downgraded: upgrade the agent',
      state.tokenRefused && 'Token refused: Solace does not accept the token of the agent. Give the agent a valid token',
      state.statusSyncFailure,
      state.statusSyncError && 'Status sync error: the last three status reads of a subscription failed',
      this.integration()?.unavailableFacts?.includes('STATUS_SYNC_ERROR') && 'Status sync error: could not be loaded',
    ].filter(problem => !!problem);
  });
  protected readonly defaultPlanTypes = computed(() => {
    if (!this.integration()) {
      return COULD_NOT_BE_LOADED;
    }
    return (
      this.state()
        .defaultPlanTypes?.map(type => PLAN_TYPE_LABELS[type])
        .join(', ') || 'Not reported by the agent'
    );
  });
  protected readonly oldestRead = computed(() => {
    const oldest = this.health()?.oldestSuccessfulRead;
    if (oldest) {
      return `${age(oldest)} ago`;
    }
    return this.health()?.heldSince ? 'Not read while the integration is held' : 'No status read yet';
  });

  protected readonly subscriptionCounts = computed(() => {
    const health = this.health();
    return [
      { id: 'error', label: 'Error for more than 1 hour', value: this.stuck(health?.error) },
      { id: 'unknown', label: 'Unknown for more than 1 hour', value: this.stuck(health?.unknown) },
      { id: 'not-found', label: 'Not found in Solace for more than 24 hours', value: this.stuck(health?.notFound) },
      {
        id: 'approval-overdue',
        label: 'Approved (not live yet), more than 1 hour past the time allowed',
        value: this.stuck(health?.approvalOverdue),
      },
      {
        id: 'live-on-closed',
        label: 'Live access on a closed subscription for more than 1 hour',
        value: this.stuck(health?.liveAccessOnClosed),
      },
      {
        id: 'expired-still-live',
        label: 'Expired, with Solace access still live for more than 1 hour',
        value: this.stuck(health?.expiredStillLive),
      },
      {
        id: 'unread',
        label: 'Watched access requests the last sync could not read',
        value: this.unavailable('UNREAD_ACCESS_REQUESTS') ? COULD_NOT_BE_LOADED : this.stuck(health?.unreadAccessRequests),
      },
    ];
  });
  protected readonly leftToRemove = computed(() => [
    ...(this.health()?.accessesLeftToRemove ?? []).map(access => {
      const kind = access.kind === 'REGISTRATION' ? 'App registration' : 'Access request';
      const asked = access.listedAt ? `removal asked ${age(access.listedAt)} ago` : 'removal asked';
      const state =
        access.state === 'PENDING' ? 'removal not asked yet' : `${asked}, ${access.lastOutcome?.toLowerCase() ?? 'no answer yet'}`;
      return `${kind} of subscription ${access.subscriptionId}: ${state}`;
    }),
  ]);
  protected readonly toRemoveByHand = computed(() =>
    (this.health()?.accessesToRemoveByHand ?? []).map(access => {
      const state = access.lastKnownStatus
        ? `${providerAccessStatusLabel(access.lastKnownStatus)}, read ${age(access.lastReadAt)} ago`
        : 'Not read yet';
      return {
        ...access,
        text: `Access request ${access.accessRequestId} of closed subscription ${access.subscriptionId}: ${state}. Remove it in Event Portal.`,
      };
    }),
  );

  protected readonly products = computed(() =>
    [...(this.state().certificateOnlyAccess ?? [])].sort((a, b) => Number(!!a.confirmed) - Number(!!b.confirmed)),
  );
  protected readonly reservedPrefixCount = computed(() => this.integration()?.reservedPrefixClientIdCount ?? 0);
  protected readonly reservedPrefixUnavailable = computed(
    () => !this.integration() || this.integration().unavailableFacts?.includes('RESERVED_PREFIX_CLIENT_IDS'),
  );

  protected releaseCn(commonName: string): void {
    // A disabled button that keeps the focus still gets clicks
    if (this.acting()) {
      return;
    }
    this.actionSent.set(true);
    this.resultUnknown.set(undefined);
    this.integrationsService
      .releaseCnReservation(this.integrationId(), commonName, false)
      .pipe(
        catchError((err: HttpErrorResponse) => {
          this.snackBarService.error(err.error?.message ?? 'The CN could not be checked. Nothing was released.');
          return EMPTY;
        }),
        switchMap(preview => this.confirmRelease(preview)),
        switchMap(confirmed => (confirmed ? this.integrationsService.releaseCnReservation(this.integrationId(), commonName, true) : EMPTY)),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.actionSent.set(false)),
      )
      .subscribe({
        next: () => {
          this.snackBarService.success(`CN ${commonName} released`);
          this.readAgain();
        },
        error: (err: HttpErrorResponse) => this.onActionError(err, 'release'),
      });
  }

  protected dismissWatched(subscriptionId: string, accessRequestId: string): void {
    // A disabled button that keeps the focus still gets clicks
    if (this.acting()) {
      return;
    }
    this.actionSent.set(true);
    this.resultUnknown.set(undefined);
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData, boolean>(GioConfirmDialogComponent, {
        data: {
          title: 'Dismiss the access request',
          content:
            `Gravitee stops watching access request <code>${escape(accessRequestId)}</code> of closed subscription <code>${escape(subscriptionId)}</code>.<br/><br/>` +
            'Nothing is removed in Solace: if the access is still there, remove it in Event Portal.',
          confirmButton: 'Dismiss',
        },
        role: 'alertdialog',
        id: 'confirmDismissWatchedDialog',
      })
      .afterClosed()
      .pipe(
        filter(confirmed => confirmed),
        switchMap(() => this.integrationsService.dismissWatchedAccess(this.integrationId(), subscriptionId)),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.actionSent.set(false)),
      )
      .subscribe({
        next: () => {
          this.snackBarService.success(`Access request ${accessRequestId} dismissed`);
          this.readAgain();
        },
        error: (err: HttpErrorResponse) => this.onActionError(err, 'dismissal'),
      });
  }

  private onActionError(err: HttpErrorResponse, action: 'release' | 'dismissal'): void {
    if (isAnswerLost(err)) {
      this.resultUnknown.set(action);
      this.readAgain();
      return;
    }
    this.snackBarService.error(err.error?.message ?? err.message);
  }

  private confirmRelease({ commonName, holder, latestCertificateExpiry, warning }: CnReservationRelease) {
    const expiry = latestCertificateExpiry ? formatDate(latestCertificateExpiry, 'medium', this.locale) : 'not known';
    return this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData, boolean>(GioConfirmDialogComponent, {
        data: {
          title: 'Release the CN',
          content: [
            `CN: <code>${escape(commonName)}</code>`,
            `Held by: ${escape(holder?.name ?? holder?.id ?? 'could not be loaded')}`,
            `Latest certificate expiry: ${expiry}`,
            escape(warning),
          ].join('<br/><br/>'),
          confirmButton: 'Release CN',
        },
        role: 'alertdialog',
        id: 'confirmReleaseCnDialog',
      })
      .afterClosed();
  }

  private readAgain(): void {
    this.readingAgain.set(true);
    this.readAgain$.next();
  }

  protected declareSelfHosted(messagingServiceId: string): void {
    this.matDialog
      .open<DeclareSelfHostedDialogComponent, DeclareSelfHostedDialogData, string>(DeclareSelfHostedDialogComponent, {
        data: { messagingServiceId },
        width: '500px',
      })
      .afterClosed()
      .pipe(
        filter(acceptance => !!acceptance),
        switchMap(acceptance =>
          this.saveDeclaration(this.integrationsService.declareSelfHostedBroker(this.integrationId(), messagingServiceId, acceptance)),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.snackBarService.success(`Broker ${messagingServiceId} declared self-hosted`));
  }

  protected withdrawSelfHosted(messagingServiceId: string): void {
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData, boolean>(GioConfirmDialogComponent, {
        data: {
          title: 'Withdraw the self-hosted declaration',
          content: `Broker: <code>${escape(messagingServiceId)}</code><br/><br/>Gravitee checks certificate-only access on this broker again: new mTLS approvals of its products are held until the check passes.`,
          confirmButton: 'Withdraw',
        },
        role: 'alertdialog',
        id: 'confirmWithdrawSelfHostedDialog',
      })
      .afterClosed()
      .pipe(
        filter(confirmed => confirmed),
        switchMap(() => this.saveDeclaration(this.integrationsService.withdrawSelfHostedBroker(this.integrationId(), messagingServiceId))),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.snackBarService.success(`Self-hosted declaration of broker ${messagingServiceId} withdrawn`));
  }

  /** Whatever the answer, the integration is read again: a refusal or a lost answer means that the page may be out of date. */
  private saveDeclaration(request: Observable<unknown>): Observable<unknown> {
    this.savingDeclaration.set(true);
    return request.pipe(
      catchError((err: HttpErrorResponse) => {
        this.snackBarService.error(deletionErrorMessage(err));
        return EMPTY;
      }),
      finalize(() => {
        this.savingDeclaration.set(false);
        this.changed.emit();
      }),
    );
  }

  protected unavailable(fact: IntegrationHealthFact): boolean {
    return !!this.health()?.unavailableFacts?.includes(fact);
  }

  protected stuck(stuck?: StuckCount): string {
    if (!stuck?.count) {
      return 'None';
    }
    return stuck.oldestSince ? `${stuck.count}, the oldest for ${age(stuck.oldestSince)}` : `${stuck.count}`;
  }

  protected brokerName(read: BrokerRead): string {
    return read.msgVpnName ?? `Message VPN of ${read.messagingServiceId} (could not be loaded)`;
  }
}
