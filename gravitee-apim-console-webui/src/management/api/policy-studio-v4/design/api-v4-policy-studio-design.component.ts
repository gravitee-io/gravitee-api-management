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

import { ChangeDetectorRef, Component, OnDestroy, OnInit } from '@angular/core';
import { combineLatest, EMPTY, forkJoin, Observable, of, Subject } from 'rxjs';
import { catchError, finalize, map, switchMap, takeUntil, tap } from 'rxjs/operators';
import {
  ConnectorInfo,
  Flow as PSFlow,
  Plan as PSPlan,
  Policy as PSPolicy,
  PolicyDocumentationFetcher,
  PolicySchemaFetcher,
  SaveOutput,
  SharedPolicyGroupPolicy,
} from '@gravitee/ui-policy-studio-angular';
import { GioLicenseService } from '@gravitee/ui-particles-angular';
import { ActivatedRoute, Router } from '@angular/router';
import { Location } from '@angular/common';

import { ApiV2Service } from '../../../../services-ngx/api-v2.service';
import {
  ApiV4,
  ConnectorPlugin,
  FlowApiType,
  FlowExecution,
  isFlowApiType,
  PlanV4,
  UpdateApiV4,
  UpdatePlanV4,
} from '../../../../entities/management-api-v2';
import { IconService } from '../../../../services-ngx/icon.service';
import { ConnectorPluginsV2Service } from '../../../../services-ngx/connector-plugins-v2.service';
import { ApiPlanV2Service } from '../../../../services-ngx/api-plan-v2.service';
import { SnackBarService } from '../../../../services-ngx/snack-bar.service';
import { PolicyV2Service } from '../../../../services-ngx/policy-v2.service';
import { ResourceTypeService } from '../../../../shared/components/form-json-schema-extended/resource-type.service';
import { ApimFeature, UTMTags } from '../../../../shared/components/gio-license/gio-license-data';
import { SharedPolicyGroupsService } from '../../../../services-ngx/shared-policy-groups.service';
import { getApiProtocolTypeFromApi } from '../../../../entities/management-api-v2/plugin/apiProtocolType';
import { GioPermissionService } from '../../../../shared/components/gio-permission/gio-permission.service';
import { PLAN_GATEWAY_DETAILS_READ_PERMISSIONS } from '../../plan-gateway-details-read';

export type FlowSelection = { planIndex: number; flowIndex: number };

@Component({
  selector: 'api-v4-policy-studio-design',
  templateUrl: './api-v4-policy-studio-design.component.html',
  styleUrls: ['./api-v4-policy-studio-design.component.scss'],
  standalone: false,
})
export class ApiV4PolicyStudioDesignComponent implements OnInit, OnDestroy {
  private unsubscribe$ = new Subject<boolean>();

  public apiType: FlowApiType;
  public hasFlows = true;
  public flowExecution: FlowExecution;
  public entrypointsInfo: ConnectorInfo[];
  public endpointsInfo: ConnectorInfo[];
  public commonFlows: PSFlow[];
  public selectedFlowIndexes: FlowSelection = { planIndex: 0, flowIndex: 0 };
  public plans: PSPlan[];
  public policies: PSPolicy[];
  public sharedPolicyGroupPolicyPlugins: SharedPolicyGroupPolicy[];
  public isLoading = true;
  public isReadOnly = true;

  public trialURL: string;

  public policySchemaFetcher: PolicySchemaFetcher;

  public policyDocumentationFetcher: PolicyDocumentationFetcher;

  constructor(
    private readonly location: Location,
    private router: Router,
    private readonly activatedRoute: ActivatedRoute,
    private readonly connectorPluginsV2Service: ConnectorPluginsV2Service,
    private readonly iconService: IconService,
    private readonly apiV2Service: ApiV2Service,
    private readonly apiPlanV2Service: ApiPlanV2Service,
    private readonly snackBarService: SnackBarService,
    private readonly policyV2Service: PolicyV2Service,
    private readonly sharedPolicyGroupsService: SharedPolicyGroupsService,
    private readonly resourceTypeService: ResourceTypeService,
    private readonly gioLicenseService: GioLicenseService,
    private readonly changeDetectorRef: ChangeDetectorRef,
    private readonly permissionsService: GioPermissionService,
  ) {}

  ngOnInit(): void {
    this.activatedRoute.params
      .pipe(
        tap(() => {
          this.isLoading = true;
          this.changeDetectorRef.detectChanges();
        }),
        switchMap(params => this.loadPolicyStudioData(params)),
        takeUntil(this.unsubscribe$),
      )
      .subscribe();
    this.trialURL = this.gioLicenseService.getTrialURL({ feature: ApimFeature.APIM_DEBUG_MODE, context: UTMTags.CONTEXT_API_V4 });
  }

  ngOnDestroy() {
    this.unsubscribe$.next(true);
    this.unsubscribe$.unsubscribe();
  }

  onSave(outputSave: SaveOutput) {
    const { commonFlows, plansToUpdate, flowExecution } = outputSave;

    const updates$: Observable<unknown>[] = [];
    if (commonFlows || flowExecution) {
      updates$.push(this.updateApiFlows(commonFlows, flowExecution));
    }
    if (plansToUpdate) {
      updates$.push(this.updatePlans(plansToUpdate));
    }
    if (updates$.length === 0) {
      return;
    }

    forkJoin(updates$)
      .pipe(
        tap(() => this.snackBarService.success('Policy Studio configuration saved')),
        tap(() => this.router.navigateByUrl(this.location.path(), { skipLocationChange: true })),
        catchError(err => {
          this.snackBarService.error(err.error?.message ?? err.message);
          this.isLoading = true;
          this.changeDetectorRef.detectChanges();
          return this.loadPolicyStudioData(this.activatedRoute.snapshot.params).pipe(
            catchError(reloadErr => {
              this.isLoading = false;
              this.changeDetectorRef.detectChanges();
              this.snackBarService.error(reloadErr.error?.message ?? reloadErr.message);
              return EMPTY;
            }),
            finalize(() => {
              this.isLoading = false;
              this.changeDetectorRef.detectChanges();
            }),
          );
        }),
        takeUntil(this.unsubscribe$),
      )
      .subscribe();
  }

  onFlowSelectionChange(flowSelection: FlowSelection) {
    this.updateIndexesInURL(flowSelection);
  }

  private updateIndexesInURL(flowSelection: FlowSelection) {
    const segments = this.location.path().split('/');
    segments[segments.length - 2] = flowSelection.planIndex.toString();
    segments[segments.length - 1] = flowSelection.flowIndex.toString();
    this.location.go(segments.join('/'));
  }

  private checkAndAdjustIndexes() {
    const totalPlans = this.plans.length + 1; // Adding 1 for common flows.
    const { planIndex, flowIndex } = this.selectedFlowIndexes;

    if (planIndex < 0 || planIndex >= totalPlans) {
      this.selectedFlowIndexes = { planIndex: 0, flowIndex: 0 };
      this.updateIndexesInURL(this.selectedFlowIndexes);
    } else {
      const currentPlanFlowsLength = planIndex < this.plans.length ? this.plans[planIndex].flows.length : this.commonFlows.length;

      if (flowIndex < 0 || flowIndex >= currentPlanFlowsLength) {
        const firstAvailableFlow = this.findFirstAvailableFlow();

        if (firstAvailableFlow) {
          this.selectedFlowIndexes = firstAvailableFlow;
        } else {
          this.selectedFlowIndexes = { planIndex: 0, flowIndex: 0 };
        }
        this.updateIndexesInURL(this.selectedFlowIndexes);
      }
    }
  }

  private findFirstAvailableFlow(): FlowSelection | null {
    for (let planIdx = 0; planIdx < this.plans.length; planIdx++) {
      if (this.plans[planIdx].flows.length > 0) {
        return { planIndex: planIdx, flowIndex: 0 };
      }
    }

    if (this.commonFlows.length > 0) {
      return { planIndex: this.plans.length, flowIndex: 0 };
    }

    return null;
  }

  private loadPolicyStudioData(params: Record<string, string | number>) {
    return combineLatest([
      this.apiV2Service.get(this.activatedRoute.snapshot.params.apiId).pipe(map(api => api as ApiV4)),
      this.connectorPluginsV2Service.listAllEntrypointPlugins(),
      this.connectorPluginsV2Service.listAllEndpointPlugins(),
      // A caller who cannot read the plan gateway details would get the plan summaries, without their flows, or no plan at all
      // without api-plan-r: the studio then edits the API flows only and does not request the plans
      this.permissionsService.hasAllMatching(PLAN_GATEWAY_DETAILS_READ_PERMISSIONS)
        ? this.apiPlanV2Service
            .list(this.activatedRoute.snapshot.params.apiId, undefined, ['PUBLISHED', 'DEPRECATED'], undefined, undefined, 1, 9999)
            .pipe(map(apiPlansResponse => apiPlansResponse.data))
        : of([]),
      this.policyV2Service.list(),
      this.sharedPolicyGroupsService.getSharedPolicyGroupPolicyPlugin(),
    ]).pipe(
      tap(([api, entrypoints, endpoints, plans, policies, sharedPolicyGroupPolicyPlugins]) => {
        if (!isFlowApiType(api.type)) {
          this.hasFlows = false;
          this.isLoading = false;
          this.changeDetectorRef.detectChanges();
          return;
        }
        this.hasFlows = true;
        this.apiType = api.type;
        this.flowExecution = api.flowExecution;

        this.policySchemaFetcher = policy => this.policyV2Service.getSchema(policy.id, getApiProtocolTypeFromApi(api));
        this.policyDocumentationFetcher = policy => this.policyV2Service.getDocumentation(policy.id, getApiProtocolTypeFromApi(api));

        this.entrypointsInfo = api.listeners.flatMap(listener =>
          listener.entrypoints.map(entrypoint =>
            this.toConnectorInfo(
              entrypoint.type,
              entrypoints.find(entrypointPlugin => entrypointPlugin.id === entrypoint.type),
            ),
          ),
        );

        this.endpointsInfo = (api.endpointGroups ?? []).flatMap(endpointGroup =>
          endpointGroup.endpoints.map(endpoint =>
            this.toConnectorInfo(
              endpoint.type,
              endpoints.find(endpointPlugin => endpointPlugin.id === endpoint.type),
            ),
          ),
        );

        this.commonFlows = api.flows;

        this.plans = plans.map(plan => ({
          id: plan.id,
          name: plan.name,
          flows: plan.flows ?? [],
        }));

        this.policies = policies.map(policy => ({
          ...policy,
          icon: this.iconService.registerSvg(policy.id, policy.icon),
        }));
        this.sharedPolicyGroupPolicyPlugins = sharedPolicyGroupPolicyPlugins.map(plugin => ({
          id: plugin.id,
          name: plugin.name,
          description: plugin.description,
          prerequisiteMessage: plugin.prerequisiteMessage,
          policyId: plugin.policyId,
          phase: plugin.phase,
          apiType: plugin.apiType,
        }));

        this.resourceTypeService.setResources(api.resources ?? []);

        this.selectedFlowIndexes.planIndex = Number(params['planIndex'] ?? 0);
        this.selectedFlowIndexes.flowIndex = Number(params['flowIndex'] ?? 0);
        this.checkAndAdjustIndexes();
        this.isReadOnly = !this.permissionsService.hasAnyMatching(['api-definition-u']) || api.definitionContext.origin === 'KUBERNETES';
        this.isLoading = false;
        this.changeDetectorRef.detectChanges();
      }),
    );
  }

  private toConnectorInfo(type: string, plugin: ConnectorPlugin | undefined): ConnectorInfo {
    return {
      type,
      icon: plugin?.icon ? this.iconService.registerSvg(type, plugin.icon) : 'gio:language',
      name: plugin?.name ?? type,
      supportedModes: [...(plugin?.supportedModes ?? [])],
    };
  }

  private updateApiFlows(commonFlows: PSFlow[], flowExecution: FlowExecution) {
    return this.apiV2Service.get(this.activatedRoute.snapshot.params.apiId).pipe(
      switchMap((api: ApiV4) => {
        const updatedApi: UpdateApiV4 = {
          ...api,
          ...(commonFlows ? { flows: commonFlows } : {}),
          ...(flowExecution ? { flowExecution } : {}),
        };

        return this.apiV2Service.update(this.activatedRoute.snapshot.params.apiId, updatedApi);
      }),
      takeUntil(this.unsubscribe$),
    );
  }

  private updatePlans(plans: PSPlan[]) {
    const updatePlan$ = (plan: PSPlan) =>
      this.apiPlanV2Service.get(this.activatedRoute.snapshot.params.apiId, plan.id).pipe(
        switchMap((apiPlan: PlanV4) => {
          const updatedApiPlan: UpdatePlanV4 = {
            ...apiPlan,
            flows: plan.flows,
          };

          return this.apiPlanV2Service.update(this.activatedRoute.snapshot.params.apiId, apiPlan.id, updatedApiPlan);
        }),
        switchMap(() => this.apiV2Service.refreshLastApiFetch()),
      );

    return forkJoin(plans.map(plan => updatePlan$(plan)));
  }
}
