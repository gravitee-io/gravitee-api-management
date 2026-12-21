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

import { AsyncPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, Input, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { BehaviorSubject, catchError, filter, forkJoin, map, Observable, switchMap, tap, throwError } from 'rxjs';
import { of } from 'rxjs/internal/observable/of';

import { SubscriptionConsumerConfigurationComponent } from './subscription-consumer-configuration';
import { ApiAccessComponent } from '../../../../../components/api-access/api-access.component';
import { BannerComponent } from '../../../../../components/banner/banner.component';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../../../../components/confirm-dialog/confirm-dialog.component';
import { LoaderComponent } from '../../../../../components/loader/loader.component';
import { SubscriptionInfoComponent } from '../../../../../components/subscription-info/subscription-info.component';
import { Api } from '../../../../../entities/api/api';
import { Application } from '../../../../../entities/application/application';
import { UserApiPermissions, UserApplicationPermissions } from '../../../../../entities/permission/permission';
import { PlanMode, PlanSecurityEnum, PlanUsageConfiguration } from '../../../../../entities/plan/plan';
import {
  SubscriptionConsumerStatusEnum,
  SubscriptionConsumerConfiguration,
  SubscriptionDataKeys,
  SubscriptionsResponse,
  Subscription,
} from '../../../../../entities/subscription';
import { CapitalizeFirstPipe } from '../../../../../pipe/capitalize-first.pipe';
import { ApiService } from '../../../../../services/api.service';
import { ApplicationService } from '../../../../../services/application.service';
import { PermissionsService } from '../../../../../services/permissions.service';
import { PlanService } from '../../../../../services/plan.service';
import { ApiDocumentationNavigationTarget, PortalNavigationItemsService } from '../../../../../services/portal-navigation-items.service';
import { SubscriptionService } from '../../../../../services/subscription.service';
import { toUserFacingErrorDetail } from '../../../../../utils/backend-error';

interface SubscriptionDetailsVM {
  result?: SubscriptionDetailsData;
  error?: boolean;
}

interface SubscriptionDetailsData {
  application: Application;
  planName: string;
  planSecurity?: PlanSecurityEnum;
  planMode: PlanMode;
  planUsageConfiguration: PlanUsageConfiguration;
  subscription: Subscription;
  consumerStatus: SubscriptionConsumerStatusEnum;
  failureCause?: string;
  createdAt?: string;
  updatedAt?: string;
  apiKeys?: SubscriptionDataKeys[];
  entrypointUrls?: string[];
  clientId?: string;
  clientSecret?: string;
  api?: Api;
  apiName?: string;
  hasDocumentationAccess: boolean;
  canManageApiKey: boolean;
  canCloseSubscription: boolean;
  documentationNavigationTarget?: ApiDocumentationNavigationTarget;
  consumerConfiguration?: SubscriptionConsumerConfiguration;
}

@Component({
  imports: [
    MatCardModule,
    AsyncPipe,
    FormsModule,
    MatFormFieldModule,
    MatInputModule,
    ReactiveFormsModule,
    AsyncPipe,
    ApiAccessComponent,
    BannerComponent,
    SubscriptionInfoComponent,
    LoaderComponent,
    SubscriptionConsumerConfigurationComponent,
  ],
  providers: [CapitalizeFirstPipe],
  selector: 'app-subscriptions-details',
  styleUrl: './subscriptions-details.component.scss',
  templateUrl: './subscriptions-details.component.html',
})
export class SubscriptionsDetailsComponent implements OnInit {
  @Input()
  apiId!: string;

  @Input()
  subscriptionId!: string;

  _subscriptionDetails = new BehaviorSubject<boolean>(true);

  subscriptionDetails$: Observable<SubscriptionDetailsVM> = of();

  isLoadingStatus: boolean = true;

  readonly hasCloseSubscriptionFailed = signal(false);
  readonly closeSubscriptionErrorDetail = signal<string | null>(null);

  constructor(
    private subscriptionService: SubscriptionService,
    private apiService: ApiService,
    private applicationService: ApplicationService,
    private permissionsService: PermissionsService,
    private portalNavigationItemsService: PortalNavigationItemsService,
    private destroyRef: DestroyRef,
    private planService: PlanService,
    public dialog: MatDialog,
  ) {}

  ngOnInit() {
    this.subscriptionDetails$ = this.loadDetails();
  }

  closeSubscription() {
    const dialogData: ConfirmDialogData = {
      title: $localize`:@@titleCancelSubscriptionDialog:Close this subscription?`,
      content: $localize`:@@contentCancelSubscriptionDialog:You will lose access to the API.`,
      confirmLabel: $localize`:@@confirmCancelSubscriptionDialog:Yes, close`,
      cancelLabel: $localize`:@@cancelCancelSubscriptionDialog:Cancel`,
    };
    this.dialog
      .open<ConfirmDialogComponent, ConfirmDialogData, boolean>(ConfirmDialogComponent, {
        role: 'alertdialog',
        id: 'confirmDialog',
        data: dialogData,
      })
      .afterClosed()
      .pipe(
        filter(confirmed => !!confirmed),
        tap(() => this.hasCloseSubscriptionFailed.set(false)),
        switchMap(() => this.subscriptionService.close(this.subscriptionId)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: _ => this._subscriptionDetails.next(true),
        error: (error: unknown) => {
          this.closeSubscriptionErrorDetail.set(toUserFacingErrorDetail(error));
          this.hasCloseSubscriptionFailed.set(true);
        },
      });
  }

  resumeConsumerStatus() {
    this.isLoadingStatus = true;
    this.subscriptionService
      .resumeConsumerStatus(this.subscriptionId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: _ => {
          this._subscriptionDetails.next(true);
        },
        error: err => {
          this.isLoadingStatus = false;
          console.error(err);
        },
      });
  }

  reloadSubscriptionDetails() {
    this.hasCloseSubscriptionFailed.set(false);
    this._subscriptionDetails.next(true);
  }

  private getApiPermissions$(): Observable<UserApiPermissions | undefined> {
    return this.permissionsService.getApiPermissions(this.apiId).pipe(
      catchError(error => {
        if (error instanceof HttpErrorResponse && error.status === 404) {
          return of(undefined);
        }

        return throwError(() => error);
      }),
    );
  }

  private getApplicationPermissions$(applicationId: string): Observable<UserApplicationPermissions | undefined> {
    return this.permissionsService.getApplicationPermissions(applicationId).pipe(
      catchError(error => {
        if (error instanceof HttpErrorResponse && error.status === 404) {
          return of(undefined);
        }

        return throwError(() => error);
      }),
    );
  }

  private canRevokeApiKey(apiPermissions?: UserApiPermissions, applicationPermissions?: UserApplicationPermissions): boolean {
    return !!apiPermissions?.SUBSCRIPTION?.includes('U') || !!applicationPermissions?.SUBSCRIPTION?.includes('U');
  }

  // The Portal API closes a subscription only with the application SUBSCRIPTION delete permission; API permissions do not grant it.
  private canCloseSubscription(applicationPermissions?: UserApplicationPermissions): boolean {
    return !!applicationPermissions?.SUBSCRIPTION?.includes('D');
  }

  private loadDetails() {
    return this._subscriptionDetails.pipe(
      switchMap(() =>
        forkJoin({
          subscription: this.subscriptionService.get(this.subscriptionId),
          apiPermissions: this.getApiPermissions$(),
        }),
      ),
      switchMap(({ subscription, apiPermissions }) =>
        forkJoin({
          subscription: of(subscription),
          apiPermissions: of(apiPermissions),
          plan: this.getPlanData$(subscription.plan),
          api: apiPermissions ? this.apiService.detailsForSubscribedApi(this.apiId).pipe(catchError(() => of(null))) : of(null),
          application: this.applicationService.get(subscription.application),
          applicationPermissions: this.getApplicationPermissions$(subscription.application),
          hasDocumentationAccess: of(!!apiPermissions),
          documentationNavigationTarget: apiPermissions
            ? this.portalNavigationItemsService.searchNavigationItemsWithApis(1, this.apiId, 10).pipe(
                map(res => {
                  const item = res.data.find(i => i.id === this.apiId);
                  return item ? { rootId: item.rootId, navItemId: item.navItemId } : null;
                }),
                catchError(() => of(null)),
              )
            : of(null),
        }),
      ),
      map(
        ({
          subscription,
          apiPermissions,
          plan,
          api,
          application,
          applicationPermissions,
          hasDocumentationAccess,
          documentationNavigationTarget,
        }) => {
          const canManageApiKey = this.canRevokeApiKey(apiPermissions, applicationPermissions);
          const subscriptionDetails: SubscriptionDetailsData = {
            application,
            subscription,
            api: api ?? undefined,
            apiName: plan.apiName,
            planName: plan.name,
            planSecurity: plan.securityType,
            planMode: plan.planMode,
            planUsageConfiguration: plan.usageConfiguration,
            consumerStatus: subscription.consumerStatus,
            failureCause: subscription.failureCause,
            createdAt: subscription.created_at,
            updatedAt: subscription.updated_at,
            entrypointUrls: api?.entrypoints ?? [],
            hasDocumentationAccess,
            canManageApiKey,
            canCloseSubscription: this.canCloseSubscription(applicationPermissions),
            documentationNavigationTarget: documentationNavigationTarget ?? undefined,
          };

          if (subscription.status === 'ACCEPTED') {
            if (plan.securityType === 'API_KEY' && subscription.api) {
              return {
                result: {
                  ...subscriptionDetails,
                  apiKeys: subscription.keys ?? [],
                },
              };
            } else if (plan.securityType === 'OAUTH2' || plan.securityType === 'JWT') {
              if (application.settings.oauth) {
                return {
                  result: {
                    ...subscriptionDetails,
                    clientId: application.settings.oauth.client_id,
                    clientSecret: application.settings.oauth.client_secret,
                  },
                };
              } else if (application.settings.app) {
                return {
                  result: {
                    ...subscriptionDetails,
                    clientId: application.settings.app.client_id,
                  },
                };
              }
            }
          }

          if (plan.planMode === 'PUSH' && !!subscription.consumerConfiguration) {
            return {
              result: {
                ...subscriptionDetails,
                consumerConfiguration: subscription.consumerConfiguration,
              },
            };
          }
          return { result: subscriptionDetails };
        },
      ),
      catchError(_ => of({ error: true })),
      tap(() => (this.isLoadingStatus = false)),
    );
  }

  private getPlanData$(planId: string): Observable<{
    name: string;
    securityType?: PlanSecurityEnum;
    usageConfiguration: PlanUsageConfiguration;
    planMode: PlanMode;
    apiName?: string;
  }> {
    return this.getPlanDataFromMetadata$(planId).pipe(
      map(plan => ({
        name: plan.name ?? '',
        // A push plan has no security type: the gateway calls the consumer.
        securityType: plan.planMode === 'PUSH' ? undefined : (plan.securityType ?? 'KEY_LESS'),
        usageConfiguration: plan.usageConfiguration ?? {},
        planMode: plan.planMode ?? 'STANDARD',
        apiName: plan.apiName,
      })),
    );
  }

  // TODO check if this is still relevant
  private getPlanDataFromList$(planId: string): Observable<{
    name?: string;
    securityType?: PlanSecurityEnum;
    usageConfiguration?: PlanUsageConfiguration;
    planMode?: PlanMode;
    apiName?: string;
  }> {
    return this.planService.listForSubscribedApi(this.apiId).pipe(
      map(({ data }) => {
        if (data && data.some(p => p.id === planId)) {
          const foundPlan = data.find(plan => plan.id === planId);
          return {
            name: foundPlan?.name,
            securityType: foundPlan?.security,
            usageConfiguration: foundPlan?.usage_configuration,
            planMode: foundPlan?.mode,
          };
        }
        return {};
      }),
      catchError(_ => this.getPlanDataFromMetadata$(planId)),
    );
  }

  private getPlanDataFromMetadata$(planId: string): Observable<{
    name?: string;
    securityType?: PlanSecurityEnum;
    usageConfiguration?: PlanUsageConfiguration;
    planMode?: PlanMode;
    apiName?: string;
  }> {
    return this.subscriptionService.list({ apiIds: [this.apiId], statuses: [] }).pipe(
      catchError(_ => of({ data: [], metadata: {}, links: {} } as SubscriptionsResponse)),
      map(({ metadata }) => {
        const planMetadata = metadata[planId];
        const apiMetadata = metadata[this.apiId];
        return {
          name: planMetadata?.name,
          securityType: planMetadata?.securityType,
          planMode: planMetadata?.planMode,
          apiName: apiMetadata?.name,
        };
      }),
    );
  }
}
