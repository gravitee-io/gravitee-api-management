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
import { ChangeDetectionStrategy, ChangeDetectorRef, Component, Inject, OnInit } from '@angular/core';
import { EMPTY, Observable, Subject } from 'rxjs';
import { catchError, switchMap, takeUntil, tap } from 'rxjs/operators';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { MatDialog } from '@angular/material/dialog';
import { GIO_DIALOG_WIDTH, GioConfirmDialogComponent, GioConfirmDialogData } from '@gravitee/ui-particles-angular';
import { escape } from 'lodash';
import { ActivatedRoute, Router } from '@angular/router';

import {
  DeletionWarning,
  PlanMode,
  PlanSecurityType,
  Subscription,
  SubscriptionConsumerConfiguration,
  SubscriptionConsumerStatus,
  SubscriptionStatus,
} from '../../../../entities/management-api-v2';
import { ApiSubscriptionV2Service } from '../../../../services-ngx/api-subscription-v2.service';
import { DismissUpgradeFlagDialogComponent } from '../components/dialogs/dismiss-upgrade-flag/dismiss-upgrade-flag-dialog.component';
import {
  ApiPortalSubscriptionTransferDialogComponent,
  ApiPortalSubscriptionTransferDialogData,
  ApiPortalSubscriptionTransferDialogResult,
} from '../components/dialogs/transfer/api-portal-subscription-transfer-dialog.component';
import { SnackBarService } from '../../../../services-ngx/snack-bar.service';
import {
  ApiPortalSubscriptionChangeEndDateDialogComponent,
  ApiPortalSubscriptionChangeEndDateDialogData,
  ApiPortalSubscriptionChangeEndDateDialogResult,
} from '../components/dialogs/change-end-date/api-portal-subscription-change-end-date-dialog.component';
import {
  ApiPortalSubscriptionAcceptDialogData,
  ApiPortalSubscriptionAcceptDialogResult,
  ApiPortalSubscriptionValidateDialogComponent,
} from '../components/dialogs/validate/api-portal-subscription-validate-dialog.component';
import { Constants } from '../../../../entities/Constants';
import {
  ApiPortalSubscriptionRejectDialogComponent,
  ApiPortalSubscriptionRejectDialogResult,
} from '../components/dialogs/reject/api-portal-subscription-reject-dialog.component';
import {
  ApiPortalSubscriptionRenewDialogComponent,
  ApiPortalSubscriptionRenewDialogData,
  ApiPortalSubscriptionRenewDialogResult,
} from '../components/dialogs/renew/api-portal-subscription-renew-dialog.component';
import { GioTableWrapperFilters } from '../../../../shared/components/gio-table-wrapper/gio-table-wrapper.component';
import { describeAccessRequest, list } from '../components/federated-access/acknowledged-deletion';
import { SubscriptionApiKeysResponse } from '../../../../entities/management-api-v2/api-key';
import {
  ApiPortalSubscriptionExpireApiKeyDialogComponent,
  ApiPortalSubscriptionExpireApiKeyDialogData,
  ApiPortalSubscriptionExpireApiKeyDialogResult,
} from '../components/dialogs/expire-api-key/api-portal-subscription-expire-api-key-dialog.component';
import { ApiV2Service } from '../../../../services-ngx/api-v2.service';
import {
  canRecreateInSolace,
  canReleaseInSolace,
  clientUsernameDeletionNotice,
  isSolaceApi,
  isAnswerLost,
  recreateConfirmation,
} from '../components/federated-access/federated-access';

interface SubscriptionDetailVM {
  id: string;
  plan: { id: string; label: string; securityType: PlanSecurityType; mode: PlanMode };
  status: SubscriptionStatus;
  consumerStatus: SubscriptionConsumerStatus;
  subscribedBy: string;
  application?: { id: string; label: string; name: string; description: string };
  publisherMessage?: string;
  subscriberMessage?: string;
  failureCause?: string;
  createdAt?: Date;
  updatedAt?: Date;
  endingAt?: Date;
  pausedAt?: Date;
  processedAt?: Date;
  startingAt?: Date;
  closedAt?: Date;
  domain?: string;
  description?: string;
  consumerConfiguration?: SubscriptionConsumerConfiguration;
  metadata?: { [key: string]: string };
  origin: 'KUBERNETES' | 'MANAGEMENT';
}

interface ApiKeyVM {
  id: string;
  key: string;
  createdAt: Date;
  endDate: Date;
  isValid: boolean;
}

@Component({
  selector: 'api-subscription-detail',
  templateUrl: './api-subscription-edit.component.html',
  styleUrls: ['./api-subscription-edit.component.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  standalone: false,
})
export class ApiSubscriptionEditComponent implements OnInit {
  private unsubscribe$: Subject<boolean> = new Subject<boolean>();
  subscription: SubscriptionDetailVM;
  apiKeys: ApiKeyVM[];
  apiKeysTotalCount: number;
  filters: GioTableWrapperFilters = {
    searchTerm: '',
    pagination: { index: 1, size: 25 },
    sort: {
      active: 'isValid',
      direction: 'desc',
    },
  };
  displayedColumns: string[];
  hasSharedApiKeyMode: boolean;
  isFederatedApi: boolean;
  isSolaceApi = false;
  /** As the API returns it: the Solace access is shown from it. */
  apiSubscription: Subscription;
  /** From the sending of an action on a Solace API, or of a close in Gravitee only, until its answer is handled. */
  solaceActionPending = false;
  solaceResultUnknown = false;
  deletionWarning?: DeletionWarning;
  closedInGraviteeOnly?: { warning: string; accessRequests: string[] };
  private apiId: string;
  private canUseCustomApiKey: boolean;

  constructor(
    private readonly router: Router,
    private readonly activatedRoute: ActivatedRoute,
    @Inject(Constants) private readonly constants: Constants,
    private readonly apiService: ApiV2Service,
    private readonly apiSubscriptionService: ApiSubscriptionV2Service,
    private datePipe: DatePipe,
    private readonly matDialog: MatDialog,
    private readonly snackBarService: SnackBarService,
    private readonly changeDetectorRef: ChangeDetectorRef,
  ) {}

  ngOnInit(): void {
    this.apiId = this.activatedRoute.snapshot.params.apiId;
    this.displayedColumns = ['active-icon', 'key', 'createdAt', 'endDate', 'actions'];
    this.apiKeys = [];
    this.apiKeysTotalCount = 0;
    this.hasSharedApiKeyMode = false;

    this.apiService
      .get(this.apiId)
      .pipe(takeUntil(this.unsubscribe$))
      .subscribe(api => {
        this.isFederatedApi = api.definitionVersion === 'FEDERATED';
        this.isSolaceApi = isSolaceApi(api);
        this.changeDetectorRef.markForCheck();
      });

    this.apiSubscriptionService
      .getById(this.apiId, this.activatedRoute.snapshot.params.subscriptionId, ['plan', 'application', 'subscribedBy'])
      .pipe(
        switchMap(subscription => {
          if (subscription) {
            this.apiSubscription = subscription;
            this.solaceActionPending = false;
            this.subscription = {
              id: subscription.id,
              origin: subscription.origin,
              plan: {
                id: subscription.plan.id,
                label: subscription.plan.security?.type
                  ? `${subscription.plan.name} (${subscription.plan.security.type})`
                  : subscription.plan.name,
                securityType: subscription.plan.security?.type,
                mode: subscription.plan.mode ?? (subscription.plan.security?.type ? 'STANDARD' : 'PUSH'),
              },
              application: {
                id: subscription.application.id,
                label: `${subscription.application.name} (${subscription.application.primaryOwner.displayName}) - Type: ${subscription.application.type}`,
                name: subscription.application.name,
                description: subscription.application.description,
              },
              status: subscription.status,
              consumerStatus: subscription.consumerStatus,
              failureCause: subscription.failureCause,
              subscribedBy: subscription.subscribedBy.displayName,
              publisherMessage: subscription.publisherMessage,
              subscriberMessage: subscription.consumerMessage,
              createdAt: subscription.createdAt,
              updatedAt: subscription.updatedAt,
              pausedAt: subscription.pausedAt,
              startingAt: subscription.startingAt,
              endingAt: subscription.endingAt,
              processedAt: subscription.processedAt,
              closedAt: subscription.closedAt,
              domain:
                !subscription.application.domain || subscription.application.domain === '' ? undefined : subscription.application.domain,
              consumerConfiguration: subscription.consumerConfiguration,
              metadata: subscription.metadata,
            };

            this.canUseCustomApiKey =
              this.subscription.plan.securityType === 'API_KEY' && this.constants.env?.settings?.plan?.security?.customApiKey?.enabled;

            if (this.subscription.plan.securityType === 'API_KEY' && this.subscription.status !== 'REJECTED') {
              this.hasSharedApiKeyMode = subscription.application.apiKeyMode === 'SHARED';
            }
            return this.getApiKeysList(1, 10);
          }
          return EMPTY;
        }),
        catchError(err => {
          this.snackBarService.error(err.message); // If user is forbidden access to application getById
          return EMPTY;
        }),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(() => {
        this.changeDetectorRef.markForCheck();
        this.changeDetectorRef.detectChanges();
      });
  }

  validateSubscription() {
    this.matDialog
      .open<ApiPortalSubscriptionValidateDialogComponent, ApiPortalSubscriptionAcceptDialogData, ApiPortalSubscriptionAcceptDialogResult>(
        ApiPortalSubscriptionValidateDialogComponent,
        {
          width: GIO_DIALOG_WIDTH.MEDIUM,
          data: {
            apiId: this.apiId,
            applicationId: this.subscription.application.id,
            canUseCustomApiKey: this.canUseCustomApiKey,
            sharedApiKeyMode: this.hasSharedApiKeyMode,
            isFederated: this.isFederatedApi,
            solaceMtlsSubscription: this.isSolaceApi && this.subscription.plan.securityType === 'MTLS' ? this.apiSubscription : undefined,
          },
          role: 'alertdialog',
          id: 'validateSubscriptionDialog',
        },
      )
      .afterClosed()
      .pipe(
        switchMap(result =>
          result
            ? this.apiSubscriptionService.accept(this.subscription.id, this.apiId, {
                ...(result.customApiKey && result.customApiKey !== '' ? { customApiKey: result.customApiKey } : {}),
                ...(result.message && result.message !== '' ? { reason: result.message } : {}),
                ...(result.start ? { startingAt: result.start } : {}),
                ...(result.end ? { endingAt: result.end } : {}),
              })
            : EMPTY,
        ),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        subscription => {
          if (subscription.status === 'ACCEPTED') {
            this.snackBarService.success('Subscription validated');
          } else if (subscription.status === 'REJECTED' && subscription.publisherMessage) {
            this.snackBarService.error(`Subscription rejected: ${subscription.publisherMessage}`);
          } else {
            this.snackBarService.error(`Subscription ${subscription.status.toLowerCase()}`);
          }
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  rejectSubscription() {
    this.matDialog
      .open<ApiPortalSubscriptionRejectDialogComponent, unknown, ApiPortalSubscriptionRejectDialogResult>(
        ApiPortalSubscriptionRejectDialogComponent,
        {
          width: GIO_DIALOG_WIDTH.MEDIUM,
          data: {},
          role: 'alertdialog',
          id: 'rejectSubscriptionDialog',
        },
      )
      .afterClosed()
      .pipe(
        switchMap(result => (result ? this.apiSubscriptionService.reject(this.subscription.id, this.apiId, result.reason) : EMPTY)),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`Subscription rejected`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  transferSubscription() {
    this.matDialog
      .open<
        ApiPortalSubscriptionTransferDialogComponent,
        ApiPortalSubscriptionTransferDialogData,
        ApiPortalSubscriptionTransferDialogResult
      >(ApiPortalSubscriptionTransferDialogComponent, {
        width: GIO_DIALOG_WIDTH.MEDIUM,
        data: {
          apiId: this.apiId,
          securityType: this.subscription.plan.securityType,
          currentPlanId: this.subscription.plan.id,
          mode: this.subscription.plan.mode,
        },
        role: 'alertdialog',
        id: 'transferSubscriptionDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(result =>
          result ? this.apiSubscriptionService.transfer(this.apiId, this.subscription.id, result.selectedPlanId) : EMPTY,
        ),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`Subscription successfully transferred`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  pauseSubscription() {
    let content = 'The application will not be able to consume this API anymore.';
    if (this.subscription.plan.securityType === 'API_KEY' && !this.hasSharedApiKeyMode) {
      content += '<br/>All Api-keys associated to this subscription will be paused and unusable.';
    }
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: `Pause your subscription`,
          content,
          confirmButton: 'Pause',
        },
        role: 'alertdialog',
        id: 'confirmPauseSubscriptionDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => {
          if (confirm) {
            return this.apiSubscriptionService.pause(this.subscription.id, this.apiId);
          }
          return EMPTY;
        }),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`Subscription paused`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  resumeSubscription() {
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: `Resume your subscription`,
          content: 'The application will be able to consume your API.',
          confirmButton: 'Resume',
        },
        role: 'alertdialog',
        id: 'confirmResumeSubscriptionDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => {
          if (confirm) {
            return this.apiSubscriptionService.resume(this.subscription.id, this.apiId);
          }
          return EMPTY;
        }),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`Subscription resumed`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  resumeFailureSubscription() {
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: `Resume your failure subscription`,
          content: 'The application will be able to consume your API.',
          confirmButton: 'Resume',
        },
        role: 'alertdialog',
        id: 'confirmResumeFailureSubscriptionDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => {
          if (confirm) {
            return this.apiSubscriptionService.resumeFailure(this.subscription.id, this.apiId);
          }
          return EMPTY;
        }),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`Subscription resumed`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  changeEndDate() {
    this.matDialog
      .open<
        ApiPortalSubscriptionChangeEndDateDialogComponent,
        ApiPortalSubscriptionChangeEndDateDialogData,
        ApiPortalSubscriptionChangeEndDateDialogResult
      >(ApiPortalSubscriptionChangeEndDateDialogComponent, {
        width: GIO_DIALOG_WIDTH.MEDIUM,
        data: {
          currentEndDate: this.subscription.endingAt,
          applicationName: this.subscription.application.name,
          securityType: this.subscription.plan.securityType,
        },
        role: 'alertdialog',
        id: 'changeEndDateDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(result =>
          result
            ? this.apiSubscriptionService.update(this.apiId, this.subscription.id, {
                startingAt: this.subscription.startingAt,
                endingAt: result.endDate,
                consumerConfiguration: this.subscription.consumerConfiguration,
                metadata: this.subscription.metadata,
              })
            : EMPTY,
        ),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`End date successfully changed`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  closeSubscription() {
    let content = `${this.subscription.application.name} will no longer be able to consume your API.`;
    if (this.subscription.plan.securityType === 'API_KEY' && !this.hasSharedApiKeyMode) {
      content += '<br/>All Api-keys associated to this subscription will be closed and unusable.';
    }
    if (this.isSolaceApi && this.subscription.plan.securityType === 'MTLS') {
      content += `<br/><br/>${clientUsernameDeletionNotice(this.apiSubscription.federatedMtlsCommonName)}`;
    }
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: `Close your subscription`,
          content,
          confirmButton: 'Close',
        },
        role: 'alertdialog',
        id: 'confirmCloseSubscriptionDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => (confirm ? this.send(this.apiSubscriptionService.close(this.subscription.id, this.apiId)) : EMPTY)),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        ({ deletionWarning }) => {
          this.deletionWarning = deletionWarning;
          this.snackBarService.success(`Subscription closed`);
          this.ngOnInit();
        },
        err => this.onSendError(err),
      );
  }

  /** The first call changes nothing: the API says whether this close is allowed, and what may remain in the provider. */
  closeInGraviteeOnly() {
    this.send(this.apiSubscriptionService.closeInGraviteeOnly(this.subscription.id, this.apiId, false), true)
      .pipe(
        switchMap(({ warning, accessRequests }) => {
          this.solaceActionPending = false;
          this.changeDetectorRef.markForCheck();
          return this.matDialog
            .open<GioConfirmDialogComponent, GioConfirmDialogData, boolean>(GioConfirmDialogComponent, {
              width: GIO_DIALOG_WIDTH.MEDIUM,
              data: {
                title: 'Close in Gravitee only',
                content: `<p>${escape(warning)}</p><p>Access requests to remove in the provider:</p>${list(accessRequests.map(describeAccessRequest))}<p>This list is as of now.</p>`,
                confirmButton: 'Close in Gravitee only',
              },
              role: 'alertdialog',
              id: 'confirmCloseInGraviteeOnlyDialog',
            })
            .afterClosed();
        }),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        confirm => confirm && this.acknowledgeCloseInGraviteeOnly(),
        err => this.onSendError(err, false),
      );
  }

  private acknowledgeCloseInGraviteeOnly() {
    this.send(this.apiSubscriptionService.closeInGraviteeOnly(this.subscription.id, this.apiId, true), true)
      .pipe(takeUntil(this.unsubscribe$))
      .subscribe(
        ({ warning, accessRequests }) => {
          this.closedInGraviteeOnly = { warning, accessRequests: accessRequests.map(describeAccessRequest) };
          this.snackBarService.success('Subscription closed in Gravitee only');
          this.ngOnInit();
        },
        err => this.onSendError(err, true),
      );
  }

  get canRecreate(): boolean {
    return this.isSolaceApi && canRecreateInSolace(this.apiSubscription);
  }

  get canRelease(): boolean {
    return this.isSolaceApi && canReleaseInSolace(this.apiSubscription);
  }

  get canDismissUpgradeFlag(): boolean {
    return this.isSolaceApi && !!this.apiSubscription.endedBeforeUpgrade;
  }

  dismissUpgradeFlag() {
    this.matDialog
      .open<DismissUpgradeFlagDialogComponent, void, string>(DismissUpgradeFlagDialogComponent, {
        id: 'dismissUpgradeFlagDialog',
        width: GIO_DIALOG_WIDTH.MEDIUM,
      })
      .afterClosed()
      .pipe(
        switchMap(reason =>
          reason ? this.send(this.apiSubscriptionService.dismissUpgradeFlag(this.subscription.id, this.apiId, reason)) : EMPTY,
        ),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        () => {
          this.snackBarService.success('Flag dismissed');
          this.ngOnInit();
        },
        err => this.onSendError(err),
      );
  }

  recreateAccess() {
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: 'Recreate the access in Solace',
          content: recreateConfirmation(this.apiSubscription),
          confirmButton: 'Recreate',
        },
        role: 'alertdialog',
        id: 'confirmRecreateSubscriptionDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => (confirm ? this.send(this.apiSubscriptionService.recreate(this.subscription.id, this.apiId)) : EMPTY)),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        ({ approvalHold }) => {
          this.snackBarService.success(approvalHold ? 'Recreation on hold: the subscription stays accepted' : 'Access recreated in Solace');
          this.ngOnInit();
        },
        err => this.onSendError(err),
      );
  }

  releaseAccess() {
    let content = 'Gravitee stops watching this access, and the agent deletes it from Solace at its next status sync.';
    if (this.subscription.plan.securityType === 'MTLS') {
      content += `<br/><br/>${clientUsernameDeletionNotice(this.apiSubscription.federatedMtlsCommonName)}`;
    }
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: 'Release the access',
          content,
          confirmButton: 'Release',
        },
        role: 'alertdialog',
        id: 'confirmReleaseSubscriptionDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => (confirm ? this.send(this.apiSubscriptionService.release(this.subscription.id, this.apiId)) : EMPTY)),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        ({ deletionWarning }) => {
          this.deletionWarning = deletionWarning;
          this.snackBarService.success('Access released');
          this.ngOnInit();
        },
        err => this.onSendError(err),
      );
  }

  /** When tracked, no other action is offered until this one is refused or the subscription is read again. */
  private send<T>(action$: Observable<T>, tracked = this.isSolaceApi): Observable<T> {
    this.solaceActionPending = tracked;
    this.solaceResultUnknown = false;
    this.changeDetectorRef.markForCheck();
    return action$;
  }

  private onSendError(err: HttpErrorResponse, mayHaveChanged = this.isSolaceApi) {
    if (mayHaveChanged && isAnswerLost(err)) {
      this.solaceResultUnknown = true;
      this.changeDetectorRef.markForCheck();
      this.ngOnInit();
      return;
    }
    this.solaceActionPending = false;
    this.changeDetectorRef.markForCheck();
    this.snackBarService.error(err.error?.message ?? err.message);
  }

  renewApiKey() {
    this.matDialog
      .open<ApiPortalSubscriptionRenewDialogComponent, ApiPortalSubscriptionRenewDialogData, ApiPortalSubscriptionRenewDialogResult>(
        ApiPortalSubscriptionRenewDialogComponent,
        {
          width: GIO_DIALOG_WIDTH.MEDIUM,
          data: {
            apiId: this.apiId,
            applicationId: this.subscription.application.id,
            canUseCustomApiKey: this.canUseCustomApiKey,
          },
          role: 'alertdialog',
          id: 'renewApiKeysDialog',
        },
      )
      .afterClosed()
      .pipe(
        switchMap(result =>
          result ? this.apiSubscriptionService.renewApiKey(this.apiId, this.subscription.id, result.customApiKey) : EMPTY,
        ),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`API Key renewed`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  revokeApiKey(apiKey: ApiKeyVM) {
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: `Revoke your API Key`,
          content: `Revoke your subscription's API Key`,
          confirmButton: 'Revoke',
        },
        role: 'alertdialog',
        id: 'revokeApiKeyDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => (confirm ? this.apiSubscriptionService.revokeApiKey(this.apiId, this.subscription.id, apiKey.id) : EMPTY)),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`API Key revoked`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  expireApiKey(apiKey: ApiKeyVM) {
    this.matDialog
      .open<
        ApiPortalSubscriptionExpireApiKeyDialogComponent,
        ApiPortalSubscriptionExpireApiKeyDialogData,
        ApiPortalSubscriptionExpireApiKeyDialogResult
      >(ApiPortalSubscriptionExpireApiKeyDialogComponent, {
        width: GIO_DIALOG_WIDTH.MEDIUM,
        data: {
          expirationDate: apiKey.endDate,
        },
        role: 'alertdialog',
        id: 'expireApiKeyDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(result =>
          result ? this.apiSubscriptionService.expireApiKey(this.apiId, this.subscription.id, apiKey.id, result.expirationDate) : EMPTY,
        ),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`API Key expiration validated`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  reactivateApiKey(apiKey: ApiKeyVM) {
    this.matDialog
      .open<GioConfirmDialogComponent, GioConfirmDialogData>(GioConfirmDialogComponent, {
        data: {
          title: `Reactivate your API Key`,
          content: `Reactivate your revoked or expired API Key`,
          confirmButton: 'Reactivate',
        },
        role: 'alertdialog',
        id: 'reactivateApiKeyDialog',
      })
      .afterClosed()
      .pipe(
        switchMap(confirm => (confirm ? this.apiSubscriptionService.reactivateApiKey(this.apiId, this.subscription.id, apiKey.id) : EMPTY)),
        takeUntil(this.unsubscribe$),
      )
      .subscribe(
        _ => {
          this.snackBarService.success(`API Key reactivated`);
          this.ngOnInit();
        },
        err => this.snackBarService.error(err.message),
      );
  }

  onFiltersChanged($event: GioTableWrapperFilters) {
    // Only refresh data if not all data is shown or requested page size is less than total count
    if (this.apiKeys.length < this.apiKeysTotalCount || $event.pagination.size <= this.apiKeysTotalCount) {
      this.getApiKeysList($event.pagination.index, $event.pagination.size).subscribe();
    }
  }

  private deserializeDate(dateAsString: string): Date {
    return dateAsString === '-' ? undefined : new Date(dateAsString);
  }

  private getApiKeysList(page: number, perPage: number): Observable<SubscriptionApiKeysResponse> {
    return this.apiSubscriptionService.listApiKeys(this.apiId, this.subscription.id, page, perPage).pipe(
      tap(response => {
        this.apiKeysTotalCount = response.pagination?.totalCount;
        this.apiKeys = response.data.map(apiKey => ({
          id: apiKey.id,
          key: apiKey.key,
          createdAt: apiKey.createdAt,
          endDate: apiKey.revoked ? apiKey.revokedAt : apiKey.expireAt,
          isValid: !apiKey.revoked && !apiKey.expired,
        }));
      }),
      takeUntil(this.unsubscribe$),
    );
  }

  onConsumerConfigurationChange(consumerConfigurationToUpdate: Partial<SubscriptionConsumerConfiguration>) {
    this.apiSubscriptionService
      .getById(this.apiId, this.subscription.id)
      .pipe(
        switchMap(subscription =>
          this.apiSubscriptionService.update(this.apiId, this.subscription.id, {
            ...subscription,
            consumerConfiguration: {
              ...subscription.consumerConfiguration,
              ...consumerConfigurationToUpdate,
            },
          }),
        ),
        tap(() => {
          this.snackBarService.success('Consumer configuration updated.');
          this.ngOnInit();
        }),
        catchError(err => {
          this.snackBarService.error(err.error?.message || 'An error occurred while updating consumer configuration.');
          return EMPTY;
        }),
        takeUntil(this.unsubscribe$),
      )
      .subscribe();
  }
}
