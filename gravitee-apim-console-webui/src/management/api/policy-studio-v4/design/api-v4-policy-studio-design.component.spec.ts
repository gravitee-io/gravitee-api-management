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
import { importProvidersFrom } from '@angular/core';
import { ComponentFixture, fakeAsync, TestBed, tick } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { HttpTestingController } from '@angular/common/http/testing';
import { InteractivityChecker } from '@angular/cdk/a11y';
import { MatIconTestingModule } from '@angular/material/icon/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { GioPolicyStudioHarness } from '@gravitee/ui-policy-studio-angular/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { BehaviorSubject, of } from 'rxjs';
import { GioFormJsonSchemaModule, GioLicenseTestingModule } from '@gravitee/ui-particles-angular';
import { GioPolicyStudioComponent } from '@gravitee/ui-policy-studio-angular';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router } from '@angular/router';
import { Location } from '@angular/common';

import { ApiV4PolicyStudioDesignComponent } from './api-v4-policy-studio-design.component';

import { CONSTANTS_TESTING, GioTestingModule } from '../../../../shared/testing';
import { ApiV4PolicyStudioModule } from '../api-v4-policy-studio.module';
import {
  Api,
  ApiPlansResponse,
  ApiV4,
  ConnectorPlugin,
  fakeApiV4,
  fakeConnectorPlugin,
  fakePlanV4,
  fakePoliciesPlugin,
  fakePolicyPlugin,
  fakeProxyApiV4,
  FlowV4,
  PlanV4,
} from '../../../../entities/management-api-v2';
import { expectGetSharedPolicyGroupPolicyPluginRequest } from '../../../../services-ngx/shared-policy-groups.service.spec';
import { GioTestingPermissionProvider } from '../../../../shared/components/gio-permission/gio-permission.service';
import { SnackBarService } from '../../../../services-ngx/snack-bar.service';

describe('ApiV4PolicyStudioDesignComponent', () => {
  const API_ID = 'api-id';
  const routeParams$ = new BehaviorSubject<{ planIndex: number; flowIndex: number }>({
    planIndex: 0,
    flowIndex: 0,
  });
  const activatedRouteStub = {
    snapshot: { params: { apiId: API_ID } },
    params: routeParams$.asObservable(),
  };
  const permissions = ['api-definition-u', 'api-plan-r', 'api-gateway_definition-r'];

  let fixture: ComponentFixture<ApiV4PolicyStudioDesignComponent>;
  let component: ApiV4PolicyStudioDesignComponent;
  let loader: HarnessLoader;
  let httpTestingController: HttpTestingController;
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [NoopAnimationsModule, GioTestingModule, ApiV4PolicyStudioModule, MatIconTestingModule, GioLicenseTestingModule],
      providers: [
        {
          provide: ActivatedRoute,
          useValue: activatedRouteStub,
        },
        { provide: GioTestingPermissionProvider, useValue: permissions },
        importProvidersFrom(GioFormJsonSchemaModule),
      ],
    })
      .overrideProvider(InteractivityChecker, {
        useValue: {
          isFocusable: () => true, // This traps focus checks and so avoid warnings when dealing with
          isTabbable: () => true, // This traps focus checks and so avoid warnings when dealing with
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(ApiV4PolicyStudioDesignComponent);
    component = fixture.componentInstance;
    loader = TestbedHarnessEnvironment.loader(fixture);

    httpTestingController = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);

    // Spy on router navigateByUrl to trigger route params when called
    jest.spyOn(router, 'navigateByUrl').mockImplementation((url: any, options?: any) => {
      if (options?.skipLocationChange) {
        // Parse the URL to extract planIndex and flowIndex
        // Expected format: /apis/api-id/v4/policy-studio/{planIndex}/{flowIndex}
        const urlString = typeof url === 'string' ? url : url.toString();
        const segments = urlString.split('/');
        const planIndex = Number(segments[segments.length - 2]) || 0;
        const flowIndex = Number(segments[segments.length - 1]) || 0;

        // Simulate component re-initialization by triggering route params with actual indexes
        routeParams$.next({ planIndex, flowIndex });
      }
      return Promise.resolve(true);
    });

    fixture.detectChanges();
    (fixture.debugElement.query(By.directive(GioPolicyStudioComponent)).componentInstance as GioPolicyStudioComponent).enableSavingTimer =
      false;
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  describe('KUBERNETES API origin', () => {
    let api: ApiV4;
    let planA: PlanV4;
    let policyStudioHarness: GioPolicyStudioHarness;

    beforeEach(async () => {
      api = fakeApiV4({
        id: API_ID,
        definitionContext: {
          origin: 'KUBERNETES',
        },
        name: 'my brand new API',
        type: 'MESSAGE',
        listeners: [
          {
            type: 'SUBSCRIPTION',
            entrypoints: [
              {
                type: 'webhook',
              },
            ],
          },
        ],
        endpointGroups: [
          {
            name: 'default-group',
            type: 'kafka',
            endpoints: [
              {
                name: 'default',
                type: 'kafka',
                weight: 1,
                inheritConfiguration: false,
                configuration: {
                  bootstrapServers: 'localhost:9092',
                },
              },
            ],
          },
        ],
        flows: [
          {
            name: 'my flow',
            enabled: true,
            selectors: [
              {
                channel: 'my-channel',
                channelOperator: 'EQUALS',
                type: 'CHANNEL',
              },
            ],
          },
        ],
      });

      planA = fakePlanV4({
        name: 'PlanA',
        flows: [
          {
            name: 'PlanA flow',
            selectors: [
              {
                type: 'CHANNEL',
                channel: 'my-channel',
                pathOperator: 'STARTS_WITH',
                condition: 'The condition',
                entrypoints: [],
                operations: [],
              },
            ],
            request: [
              {
                name: 'Mock',
                description: 'Saying hello to the world',
                enabled: true,
                policy: 'mock',
                configuration: { content: 'Hello world', status: '200' },
              },
            ],
            response: [],
            subscribe: [],
            publish: [],
            enabled: true,
          },
        ],
      });

      expectEntrypointsGetRequest([{ id: 'webhook', name: 'Webhook', supportedModes: ['SUBSCRIBE'] }]);
      expectEndpointsGetRequest([{ id: 'kafka', name: 'Kafka', supportedModes: ['PUBLISH', 'SUBSCRIBE'] }]);
      expectGetPolicies();
      expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);

      expectListApiPlans(API_ID, [planA]);
      expectGetApi(api);
      policyStudioHarness = await loader.getHarness(GioPolicyStudioHarness);
    });

    it('should make policy studio readonly', async () => {
      const isReadOnly = await policyStudioHarness.isReadOnly();
      expect(isReadOnly).toBe(true);
    });
  });

  describe('without the plan gateway read permissions', () => {
    let policyStudioHarness: GioPolicyStudioHarness;

    // Before the component of each test is initialised by the outer beforeEach
    beforeAll(() => permissions.splice(permissions.indexOf('api-gateway_definition-r'), 1));
    afterAll(() => permissions.push('api-gateway_definition-r'));

    beforeEach(async () => {
      const api = fakeApiV4({
        id: API_ID,
        type: 'MESSAGE',
        listeners: [{ type: 'SUBSCRIPTION', entrypoints: [{ type: 'webhook' }] }],
        flows: [
          {
            name: 'my flow',
            enabled: true,
            selectors: [{ type: 'CHANNEL', channel: 'my-channel', channelOperator: 'EQUALS' }],
          },
        ],
      });

      expectEntrypointsGetRequest([{ id: 'webhook', name: 'Webhook', supportedModes: ['SUBSCRIBE'] }]);
      expectEndpointsGetRequest([{ id: 'kafka', name: 'Kafka', supportedModes: ['PUBLISH', 'SUBSCRIBE'] }]);
      expectGetPolicies();
      expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);
      expectGetApi(api);
      policyStudioHarness = await loader.getHarness(GioPolicyStudioHarness);
    });

    it('should show the API flows only, without requesting the plans', async () => {
      httpTestingController.expectNone(
        `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/plans?page=1&perPage=9999&statuses=PUBLISHED,DEPRECATED`,
      );
      expect(component.plans).toEqual([]);
      expect((await policyStudioHarness.getFlowsMenu()).map(group => group.name)).toEqual(['All plans']);
    });
  });

  describe('API returned without endpoint groups', () => {
    let policyStudioHarness: GioPolicyStudioHarness;

    beforeEach(async () => {
      const api = fakeApiV4({
        id: API_ID,
        type: 'MESSAGE',
        listeners: [{ type: 'SUBSCRIPTION', entrypoints: [{ type: 'webhook' }] }],
        endpointGroups: undefined,
        flows: [
          {
            name: 'my flow',
            enabled: true,
            selectors: [{ type: 'CHANNEL', channel: 'my-channel', channelOperator: 'EQUALS' }],
          },
        ],
      });

      expectEntrypointsGetRequest([{ id: 'webhook', name: 'Webhook', supportedModes: ['SUBSCRIBE'] }]);
      expectEndpointsGetRequest([{ id: 'kafka', name: 'Kafka', supportedModes: ['PUBLISH', 'SUBSCRIBE'] }]);
      expectGetPolicies();
      expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);
      expectListApiPlans(API_ID, [fakePlanV4({ name: 'PlanA' })]);
      expectGetApi(api);
      policyStudioHarness = await loader.getHarness(GioPolicyStudioHarness);
    });

    it('should display the API flows, with phases disabled as no endpoint is shown', async () => {
      const flowsMenu = await policyStudioHarness.getFlowsMenu();
      expect(flowsMenu.find(group => group.name === 'All plans')?.flows.map(flow => flow.name)).toEqual(['my flow']);

      await policyStudioHarness.selectFlowInMenu('my flow');
      expect(await (await policyStudioHarness.getSelectedFlowPhase('SUBSCRIBE')).getSteps()).toEqual('DISABLED');
    });
  });

  describe('MESSAGE API type', () => {
    let api: ApiV4;
    let planA: PlanV4;
    let policyStudioHarness: GioPolicyStudioHarness;

    beforeEach(async () => {
      api = fakeApiV4({
        id: API_ID,
        definitionContext: {
          origin: 'MANAGEMENT',
        },
        name: 'my brand new API',
        type: 'MESSAGE',
        listeners: [
          {
            type: 'SUBSCRIPTION',
            entrypoints: [
              {
                type: 'webhook',
              },
            ],
          },
        ],
        endpointGroups: [
          {
            name: 'default-group',
            type: 'kafka',
            endpoints: [
              {
                name: 'default',
                type: 'kafka',
                weight: 1,
                inheritConfiguration: false,
                configuration: {
                  bootstrapServers: 'localhost:9092',
                },
              },
            ],
          },
        ],
        flows: [
          {
            name: 'my flow',
            enabled: true,
            selectors: [
              {
                channel: 'my-channel',
                channelOperator: 'EQUALS',
                type: 'CHANNEL',
              },
            ],
          },
        ],
      });

      planA = fakePlanV4({
        name: 'PlanA',
        flows: [
          {
            name: 'PlanA flow',
            selectors: [
              {
                type: 'CHANNEL',
                channel: 'my-channel',
                pathOperator: 'STARTS_WITH',
                condition: 'The condition',
                entrypoints: [],
                operations: [],
              },
            ],
            request: [
              {
                name: 'Mock',
                description: 'Saying hello to the world',
                enabled: true,
                policy: 'mock',
                configuration: { content: 'Hello world', status: '200' },
              },
            ],
            response: [],
            subscribe: [],
            publish: [],
            enabled: true,
          },
        ],
      });

      expectEntrypointsGetRequest([{ id: 'webhook', name: 'Webhook', supportedModes: ['SUBSCRIBE'] }]);
      expectEndpointsGetRequest([{ id: 'kafka', name: 'Kafka', supportedModes: ['PUBLISH', 'SUBSCRIBE'] }]);
      expectGetPolicies();
      expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);

      expectListApiPlans(API_ID, [planA]);
      expectGetApi(api);

      policyStudioHarness = await loader.getHarness(GioPolicyStudioHarness);
    });

    it('should not make policy studio readonly', async () => {
      const isReadOnly = await policyStudioHarness.isReadOnly();
      expect(isReadOnly).toBe(false);
    });

    it('should display simple policy studio', async () => {
      // Check that the component is correctly initialized
      expect(component.apiType).toEqual('MESSAGE');
      expect(component.commonFlows.length).toEqual(1);
      expect(component.endpointsInfo.length).toEqual(1);
      expect(component.entrypointsInfo.length).toEqual(1);
      expect(component.plans.length).toEqual(1);

      const policyStudioHarness = await loader.getHarness(GioPolicyStudioHarness);

      expect(await policyStudioHarness.getFlowsMenu()).toEqual([
        {
          name: planA.name,
          flows: [
            {
              infos: 'PUBSUBmy-channel',
              isSelected: true,
              name: 'PlanA flow',
              hasCondition: true,
            },
          ],
        },
        {
          name: 'All plans',
          flows: [
            {
              infos: 'PUBSUBmy-channel',
              isSelected: false,
              name: 'my flow',
              hasCondition: true,
            },
          ],
        },
      ]);
    });

    it('should add api flow', async () => {
      const flowToAdd: FlowV4 = {
        name: 'New common flow',
        selectors: [
          {
            type: 'CHANNEL',
            channel: 'my-channel',
            pathOperator: 'STARTS_WITH',
            condition: 'The condition',
          },
        ],
      };

      await policyStudioHarness.addFlow('All plans', flowToAdd);
      await policyStudioHarness.save();

      const updatedApi: ApiV4 = {
        ...api,
        flows: [
          {
            enabled: true,
            name: 'my flow',
            selectors: [
              {
                channel: 'my-channel',
                channelOperator: 'EQUALS',
                type: 'CHANNEL',
              },
            ],
          },
          {
            enabled: true,
            name: flowToAdd.name,
            selectors: [
              {
                channel: 'my-channel',
                channelOperator: 'EQUALS',
                entrypoints: [],
                operations: [],
                type: 'CHANNEL',
              },
            ],
          },
        ],
      };

      // Fetch fresh API before save
      expectGetApi(api);
      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`,
        method: 'PUT',
      });
      expect(req.request.body.flows).toEqual([
        {
          enabled: true,
          name: 'my flow',
          selectors: [
            {
              channel: 'my-channel',
              channelOperator: 'EQUALS',
              type: 'CHANNEL',
            },
          ],
        },
        {
          enabled: true,
          name: flowToAdd.name,
          selectors: [
            {
              channel: 'my-channel',
              channelOperator: 'EQUALS',
              entrypoints: [],
              operations: [],
              type: 'CHANNEL',
            },
          ],
        },
      ]);
      req.flush(updatedApi);

      expectNewNgOnInit();
    });

    it('should add plan flow', async () => {
      const flowToAdd: FlowV4 = {
        name: 'New plan flow',
        selectors: [
          {
            type: 'CHANNEL',
            channel: 'my-channel',
            pathOperator: 'STARTS_WITH',
            condition: 'The condition',
          },
        ],
      };

      await policyStudioHarness.addFlow(planA.name, flowToAdd);
      await policyStudioHarness.save();

      // Fetch fresh Plan before save
      expectGetPlan(api.id, planA);
      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}/plans/${planA.id}`,
        method: 'PUT',
      });
      expect(req.request.body.flows).toEqual([
        planA.flows[0],
        {
          enabled: true,
          name: flowToAdd.name,
          selectors: [
            {
              channel: 'my-channel',
              channelOperator: 'EQUALS',
              entrypoints: [],
              operations: [],
              type: 'CHANNEL',
            },
          ],
        },
      ]);
      req.flush(planA);
      expectGetApi(api);
      expectNewNgOnInit();
    });

    it('should save flow execution configuration', async () => {
      await policyStudioHarness.setFlowExecutionConfig({
        mode: 'BEST_MATCH',
        matchRequired: true,
      });
      await policyStudioHarness.save();

      // Fetch fresh API before save
      expectGetApi(api);
      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`,
        method: 'PUT',
      });
      expect(req.request.body.flows).toEqual([
        {
          enabled: true,
          name: 'my flow',
          selectors: [
            {
              channel: 'my-channel',
              channelOperator: 'EQUALS',
              type: 'CHANNEL',
            },
          ],
        },
      ]);
      expect(req.request.body.flowExecution).toEqual({
        mode: 'BEST_MATCH',
        matchRequired: true,
      });
      req.flush(api);

      expectNewNgOnInit();
    });

    it('should save add api flow and save flow execution configuration', async () => {
      const flowToAdd: FlowV4 = {
        name: 'New common flow',
        selectors: [
          {
            type: 'CHANNEL',
            channel: 'my-channel',
            pathOperator: 'STARTS_WITH',
            condition: 'The condition',
          },
        ],
      };

      await policyStudioHarness.addFlow('All plans', flowToAdd);
      await policyStudioHarness.setFlowExecutionConfig({
        mode: 'BEST_MATCH',
        matchRequired: true,
      });
      await policyStudioHarness.save();

      // Fetch fresh API before save
      expectGetApi(api);
      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`,
        method: 'PUT',
      });
      expect(req.request.body.flows).toEqual([
        {
          enabled: true,
          name: 'my flow',
          selectors: [
            {
              channel: 'my-channel',
              channelOperator: 'EQUALS',
              type: 'CHANNEL',
            },
          ],
        },
        {
          enabled: true,
          name: flowToAdd.name,
          selectors: [
            {
              channel: 'my-channel',
              channelOperator: 'EQUALS',
              entrypoints: [],
              operations: [],
              type: 'CHANNEL',
            },
          ],
        },
      ]);
      expect(req.request.body.flowExecution).toEqual({
        mode: 'BEST_MATCH',
        matchRequired: true,
      });
      req.flush(api);

      expectNewNgOnInit();
    });

    it('should add step policy into "my flow"', async () => {
      const policyToAdd = fakePolicyPlugin();

      // Override Fetcher function
      component.policySchemaFetcher = _policy => {
        return of({});
      };
      component.policyDocumentationFetcher = _policy => {
        return of('');
      };

      await policyStudioHarness.selectFlowInMenu('my flow');

      const requestPhase = await policyStudioHarness.getSelectedFlowPhase('REQUEST');

      await requestPhase.addStep(0, {
        policyName: policyToAdd.name,
        description: 'My policy step description',
      });
      expect(await requestPhase.getSteps()).toEqual([
        {
          name: 'Webhook',
          type: 'connector',
        },
        {
          name: policyToAdd.name,
          description: 'My policy step description',
          type: 'step',
          hasCondition: false,
        },
        {
          name: 'Kafka',
          type: 'connector',
        },
      ]);

      await policyStudioHarness.save();

      // Fetch fresh API before save
      expectGetApi(api);
      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`,
        method: 'PUT',
      });
      expect(req.request.body.flows).toEqual([
        {
          enabled: true,
          name: 'my flow',
          request: [
            {
              description: 'My policy step description',
              enabled: true,
              name: 'Test policy',
              policy: 'test-policy',
              condition: undefined,
              messageCondition: undefined,
              configuration: {},
            },
          ],
          selectors: [
            {
              channel: 'my-channel',
              channelOperator: 'EQUALS',
              type: 'CHANNEL',
            },
          ],
        },
      ]);
    });

    it('should edit step into "PlanA"', async () => {
      // Override Fetcher function
      component.policySchemaFetcher = _policy => {
        return of({
          properties: {
            content: {
              type: 'string',
            },
            status: {
              type: 'string',
            },
          },
        });
      };
      component.policyDocumentationFetcher = _policy => {
        return of('');
      };

      await policyStudioHarness.selectFlowInMenu('PlanA');

      const requestPhase = await policyStudioHarness.getSelectedFlowPhase('REQUEST');
      await requestPhase.editStep(0, {
        description: 'New step description',
      });

      expect(await requestPhase.getSteps()).toEqual([
        {
          name: 'Webhook',
          type: 'connector',
        },
        {
          name: 'Mock',
          description: 'New step description',
          type: 'step',
          hasCondition: false,
        },
        {
          name: 'Kafka',
          type: 'connector',
        },
      ]);

      await policyStudioHarness.save();

      // Fetch fresh Plan before save
      expectGetPlan(api.id, planA);
      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}/plans/${planA.id}`,
        method: 'PUT',
      });
      expect(req.request.body.flows).toEqual([
        {
          ...planA.flows[0],
          request: [
            {
              ...planA.flows[0].request[0],
              description: 'New step description',
            },
          ],
        },
      ]);
    });

    describe('Plan/Flow indexes handling', () => {
      let location: Location;
      let goSpy: jest.SpyInstance;

      beforeEach(() => {
        location = TestBed.inject(Location);
        goSpy = jest.spyOn(location, 'go').mockImplementation(() => {});
        // Mock base path for URL construction
        jest.spyOn(location, 'path').mockReturnValue('/apis/api-id/v4/policy-studio/0/0');
      });

      it('should update URL when user selects a flow', async () => {
        const flowsMenu = await policyStudioHarness.getFlowsMenu();
        await policyStudioHarness.selectFlowInMenu(flowsMenu[1].flows[0].name);
        expect(goSpy).toHaveBeenCalledWith('/apis/api-id/v4/policy-studio/1/0');
      });

      it('should select the newly added flow', async () => {
        const flowToAdd: FlowV4 = {
          name: 'A new flow',
          selectors: [
            {
              type: 'CHANNEL',
              channel: 'channel1',
              pathOperator: 'EQUALS',
              condition: 'condition',
            },
          ],
        };

        await policyStudioHarness.addFlow(planA.name, flowToAdd);
        await policyStudioHarness.save();
        const selectedFlow = await policyStudioHarness.getSelectedFlowInfos();
        expect(selectedFlow).toEqual({
          Name: ['A new flow'],
          Entrypoints: ['Webhook'],
          Operations: ['PUB', 'SUB'],
          Channel: ['channel1'],
          'Channel Operator': ['EQUALS'],
        });
        // Fetch fresh Plan before save
        expectGetPlan(api.id, planA);
        const req = httpTestingController.expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}/plans/${planA.id}`,
          method: 'PUT',
        });
        req.flush(planA);
        expectGetApi(api);
        expectNewNgOnInit();
        expect(goSpy).toHaveBeenCalledWith('/apis/api-id/v4/policy-studio/0/1');
      });

      it('should reset both indexes to 0/0 for out-of-range planIndex', fakeAsync(() => {
        routeParams$.next({ planIndex: 5, flowIndex: 0 });
        fixture.detectChanges();

        expectGetApi(api);
        expectEntrypointsGetRequest([{ id: 'webhook', name: 'Webhook', supportedModes: ['SUBSCRIBE'] }]);
        expectEndpointsGetRequest([{ id: 'kafka', name: 'Kafka', supportedModes: ['PUBLISH', 'SUBSCRIBE'] }]);
        expectListApiPlans(API_ID, [planA]);
        expectGetPolicies();
        expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);

        tick();
        expect(goSpy).toHaveBeenCalledWith('/apis/api-id/v4/policy-studio/0/0');
      }));

      it('should find first available flow for out-of-range flowIndex', fakeAsync(() => {
        routeParams$.next({ planIndex: 1, flowIndex: 99 });
        fixture.detectChanges();

        expectGetApi(api);
        expectEntrypointsGetRequest([{ id: 'webhook', name: 'Webhook', supportedModes: ['SUBSCRIBE'] }]);
        expectEndpointsGetRequest([{ id: 'kafka', name: 'Kafka', supportedModes: ['PUBLISH', 'SUBSCRIBE'] }]);
        expectListApiPlans(API_ID, [planA]);
        expectGetPolicies();
        expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);

        tick();
        // With the new logic, it should find the first available flow (plan 0, flow 0 from the setup)
        expect(goSpy).toHaveBeenCalledWith('/apis/api-id/v4/policy-studio/0/0');
      }));

      it('should return first plan with flows when available', () => {
        component.plans = [
          { id: '1', name: 'Plan 1', flows: [] },
          { id: '2', name: 'Plan 2', flows: [{ name: 'Flow 1' } as any] },
          { id: '3', name: 'Plan 3', flows: [{ name: 'Flow 2' } as any] },
        ];
        component.commonFlows = [];

        const result = component['findFirstAvailableFlow']();

        expect(result).toEqual({ planIndex: 1, flowIndex: 0 });
      });
    });
  });

  describe('AUTHZ API type', () => {
    beforeEach(() => {
      expectEntrypointsGetRequest([]);
      expectEndpointsGetRequest([]);
      expectGetPolicies();
      expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);
      expectListApiPlans(API_ID, []);
      expectGetApi(fakeProxyApiV4({ id: API_ID, type: 'AUTHZ' }));
    });

    it('should display an empty state instead of the policy studio', async () => {
      expect(await loader.getHarnessOrNull(GioPolicyStudioHarness)).toBeNull();
      expect(fixture.nativeElement.querySelector('gio-card-empty-state')?.textContent).toContain('Policies not available');
    });

    it('should display the policy studio again when a reload returns an API with flows', async () => {
      routeParams$.next({ planIndex: 0, flowIndex: 0 });
      expectPolicyStudioReload(fakeProxyApiV4({ id: API_ID }), fakePlanV4({ name: 'Keyless' }));

      expect(await loader.getHarnessOrNull(GioPolicyStudioHarness)).not.toBeNull();
    });
  });

  describe('Save error handling', () => {
    let api: ApiV4;
    let plan: PlanV4;
    let snackBarService: SnackBarService;
    const validationError = {
      message: 'The flow [Invalid flow] contains an HTTP selector with an invalid wildcard path',
    };
    const invalidFlow: FlowV4 = {
      name: 'Invalid flow',
      enabled: true,
      selectors: [{ type: 'HTTP', path: '/**', pathOperator: 'EQUALS', methods: [] }],
      request: [],
      response: [],
      subscribe: [],
      publish: [],
    };

    beforeEach(() => {
      snackBarService = TestBed.inject(SnackBarService);
      jest.spyOn(snackBarService, 'error');
      jest.spyOn(snackBarService, 'success');

      api = fakeProxyApiV4({
        id: API_ID,
        flows: [
          {
            name: 'Valid API flow',
            enabled: true,
            selectors: [{ type: 'HTTP', path: '/', pathOperator: 'STARTS_WITH', methods: [] }],
            request: [],
            response: [],
            subscribe: [],
            publish: [],
          },
        ],
      });

      plan = fakePlanV4({
        name: 'Keyless',
        security: { type: 'KEY_LESS', configuration: {} },
        flows: [
          {
            name: 'Valid plan flow',
            enabled: true,
            selectors: [{ type: 'HTTP', path: '/health', pathOperator: 'EQUALS', methods: ['GET'] }],
            request: [],
            response: [],
            subscribe: [],
            publish: [],
          },
        ],
      });

      expectEntrypointsGetRequest([{ id: 'http-proxy', name: 'HTTP Proxy' }]);
      expectEndpointsGetRequest([{ id: 'http-proxy', name: 'HTTP Proxy' }]);
      expectGetPolicies();
      expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);
      expectListApiPlans(API_ID, [plan]);
      expectGetApi(api);
    });

    it('should reload plan flows from server when plan save fails', () => {
      component.onSave({
        plansToUpdate: [{ id: plan.id, name: plan.name, flows: [...plan.flows, invalidFlow] }],
      });

      expectGetPlan(api.id, plan);
      const putReq = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}/plans/${plan.id}`,
        method: 'PUT',
      });
      putReq.flush(validationError, { status: 400, statusText: 'Bad Request' });

      expectPolicyStudioReload(api, plan);

      expect(snackBarService.error).toHaveBeenCalledWith(validationError.message);
      expect(snackBarService.success).not.toHaveBeenCalled();
      expect(component.plans).toEqual([{ id: plan.id, name: plan.name, flows: plan.flows }]);
      expect(component.plans[0].flows).toHaveLength(1);
      expect(component.isLoading).toBe(false);
    });

    it('should reload api flows from server when api save fails', () => {
      component.onSave({
        commonFlows: [...api.flows, invalidFlow],
      });

      expectGetApi(api);
      const putReq = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`,
        method: 'PUT',
      });
      putReq.flush(validationError, { status: 400, statusText: 'Bad Request' });

      expectPolicyStudioReload(api, plan);

      expect(snackBarService.error).toHaveBeenCalledWith(validationError.message);
      expect(snackBarService.success).not.toHaveBeenCalled();
      expect(component.commonFlows).toEqual(api.flows);
      expect(component.commonFlows).toHaveLength(1);
      expect(component.isLoading).toBe(false);
    });
  });

  describe('plugin lookup', () => {
    const mcpStudioApi = (): ApiV4 =>
      fakeApiV4({
        id: API_ID,
        name: 'MCP Studio API',
        type: 'MCP_PROXY',
        listeners: [
          {
            type: 'HTTP',
            paths: [{ path: '/mcp-studio' }],
            entrypoints: [{ type: 'mcp-studio' }],
          },
        ],
        endpointGroups: [
          {
            name: 'default-group',
            type: 'tools-mcp',
            endpoints: [
              {
                name: 'default',
                type: 'tools-mcp',
                weight: 1,
                inheritConfiguration: false,
                configuration: { target: 'http://localhost:9999/mcp' },
              },
            ],
          },
        ],
        flows: [
          {
            name: 'my flow',
            enabled: true,
            selectors: [{ type: 'HTTP', path: '/', pathOperator: 'STARTS_WITH', methods: [] }],
          },
        ],
      });

    function loadStudio(api: ApiV4, entrypoints: Partial<ConnectorPlugin>[], endpoints: Partial<ConnectorPlugin>[]) {
      expectGetApi(api);
      expectEntrypointsGetRequest(entrypoints);
      expectEndpointsGetRequest(endpoints);
      expectListApiPlans(API_ID, []);
      expectGetPolicies();
      expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);
      fixture.detectChanges();
    }

    it('should show the name and icon of an entrypoint hidden from pickers', async () => {
      loadStudio(
        mcpStudioApi(),
        [{ id: 'mcp-studio', name: 'MCP Studio', supportedModes: ['REQUEST_RESPONSE'], supportedApiType: 'MCP_PROXY' }],
        [{ id: 'tools-mcp', name: 'MCP Tools', supportedModes: ['REQUEST_RESPONSE'], supportedApiType: 'MCP_PROXY' }],
      );

      expect(component.isLoading).toBe(false);
      expect(component.entrypointsInfo).toEqual([
        {
          type: 'mcp-studio',
          name: 'MCP Studio',
          icon: 'gio-literal:mcp-studio',
          supportedModes: ['REQUEST_RESPONSE'],
        },
      ]);
      expect(component.endpointsInfo).toEqual([
        {
          type: 'tools-mcp',
          name: 'MCP Tools',
          icon: 'gio-literal:tools-mcp',
          supportedModes: ['REQUEST_RESPONSE'],
        },
      ]);
      expect(await loader.getHarness(GioPolicyStudioHarness)).toBeTruthy();
    });

    it('should open when an entrypoint or endpoint has no matching plugin', async () => {
      loadStudio(
        mcpStudioApi(),
        [{ id: 'http-proxy', name: 'HTTP Proxy', supportedModes: ['REQUEST_RESPONSE'] }],
        [{ id: 'http-proxy', name: 'HTTP Proxy', supportedModes: ['REQUEST_RESPONSE'] }],
      );

      expect(component.isLoading).toBe(false);
      expect(component.entrypointsInfo).toEqual([
        {
          type: 'mcp-studio',
          name: 'mcp-studio',
          icon: 'gio:language',
          supportedModes: [],
        },
      ]);
      expect(component.endpointsInfo).toEqual([
        {
          type: 'tools-mcp',
          name: 'tools-mcp',
          icon: 'gio:language',
          supportedModes: [],
        },
      ]);
      expect(await loader.getHarness(GioPolicyStudioHarness)).toBeTruthy();
    });
  });

  function expectGetApi(api: Api) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`,
        method: 'GET',
      })
      .flush(api);
  }

  function expectEntrypointsGetRequest(connectors: Partial<ConnectorPlugin>[]) {
    const fullConnectors = connectors.map(partial => fakeConnectorPlugin(partial));
    httpTestingController.expectOne({ url: `${CONSTANTS_TESTING.org.v2BaseURL}/plugins/entrypoints` }).flush(fullConnectors);
  }

  function expectEndpointsGetRequest(connectors: Partial<ConnectorPlugin>[]) {
    const fullConnectors = connectors.map(partial => fakeConnectorPlugin(partial));
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.org.v2BaseURL}/plugins/endpoints`,
        method: 'GET',
      })
      .flush(fullConnectors);
  }

  function expectListApiPlans(apiId: string, plans: PlanV4[]) {
    const fakeApiPlansResponse: ApiPlansResponse = {
      data: [...plans],
    };
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/plans?page=1&perPage=9999&statuses=PUBLISHED,DEPRECATED`,
        method: 'GET',
      })
      .flush(fakeApiPlansResponse);
  }

  function expectGetPlan(apiId: string, plan: PlanV4) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/plans/${plan.id}`,
        method: 'GET',
      })
      .flush(plan);
  }

  function expectGetPolicies() {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.org.v2BaseURL}/plugins/policies`,
        method: 'GET',
      })
      .flush([fakePolicyPlugin(), ...fakePoliciesPlugin()]);
  }

  function expectNewNgOnInit() {
    // 6 requests are made on init
    expect(httpTestingController.match(() => true).length).toEqual(6);
    // Not flush it to stop test here
  }

  function expectPolicyStudioReload(api: ApiV4, plan: PlanV4) {
    expectGetApi(api);
    expectEntrypointsGetRequest([{ id: 'http-proxy', name: 'HTTP Proxy' }]);
    expectEndpointsGetRequest([{ id: 'http-proxy', name: 'HTTP Proxy' }]);
    expectListApiPlans(API_ID, [plan]);
    expectGetPolicies();
    expectGetSharedPolicyGroupPolicyPluginRequest(httpTestingController);
  }
});
