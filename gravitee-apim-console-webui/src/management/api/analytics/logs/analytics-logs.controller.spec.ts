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
import { IQService, IScope } from 'angular';

import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';

import ApiAnalyticsLogsControllerAjs from './analytics-logs.controller.ajs';

import { CONSTANTS_TESTING, GioTestingModule } from '../../../../shared/testing';
import { ApiPlanV2Service } from '../../../../services-ngx/api-plan-v2.service';
import { ApiService } from '../../../../services/api.service';
import AnalyticsService from '../../../../services/analytics.service';
import TenantService from '../../../../services/tenant.service';
import { fakePlanV2, Plan, PlanStatus } from '../../../../entities/management-api-v2';

const API_ID = 'api-id';

describe('ApiAnalyticsLogsControllerAjs', () => {
  let httpTestingController: HttpTestingController;
  let controller: ApiAnalyticsLogsControllerAjs;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [GioTestingModule] });
    httpTestingController = TestBed.inject(HttpTestingController);

    const resolved = (data: unknown) => Promise.resolve({ data });
    const apiServiceStub = {
      getSubscribers: () => resolved([]),
      get: () => resolved({ id: API_ID, proxy: { groups: [] } }),
    };
    const $q = {
      all: async (promises: Record<string, Promise<unknown>>) => {
        const keys = Object.keys(promises);
        const values = await Promise.all(Object.values(promises));
        return Object.fromEntries(keys.map((key, index) => [key, values[index]]));
      },
    };

    controller = new ApiAnalyticsLogsControllerAjs(
      apiServiceStub as unknown as ApiService,
      { $watch: jest.fn() } as unknown as IScope,
      null,
      null,
      { buildQueryFromState: () => ({}) } as unknown as AnalyticsService,
      { list: () => resolved([]) } as unknown as TenantService,
      TestBed.inject(ApiPlanV2Service),
      $q as unknown as IQService,
      CONSTANTS_TESTING,
    );
    controller['activatedRoute'] = { snapshot: { params: { apiId: API_ID }, queryParams: {} } } as unknown as ActivatedRoute;
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  it('lists every plan in the filter when the API has more than 10 plans', async () => {
    const closedBeforePublishing = Array.from({ length: 12 }, (_, index) => plan(`closed-${index}`, 'CLOSED', 0));
    const live = [plan('published-1', 'PUBLISHED', 1), plan('published-2', 'PUBLISHED', 2), plan('deprecated', 'DEPRECATED', 3)];

    controller.$onInit();
    respondWithPlans([...closedBeforePublishing, ...live]);
    await new Promise((resolve) => setTimeout(resolve));

    const listedPlanNames = controller['metadata'].plans.map((listed: Plan) => listed.name);
    expect(listedPlanNames).toHaveLength(15);
    expect(listedPlanNames).toEqual(expect.arrayContaining(['published-1', 'published-2', 'deprecated']));
  });

  it('lists published plans first, then deprecated, then closed, each by name', async () => {
    controller.$onInit();
    respondWithPlans([
      plan('Mobile', 'CLOSED', 0),
      plan('Partner', 'CLOSED', 0),
      plan('Partner', 'PUBLISHED', 1),
      plan('mobile', 'PUBLISHED', 2),
      plan('Legacy', 'DEPRECATED', 3),
    ]);
    await new Promise((resolve) => setTimeout(resolve));

    const listedPlans = controller['metadata'].plans.map((listed: Plan) => `${listed.name} ${listed.status}`);
    expect(listedPlans).toEqual(['mobile PUBLISHED', 'Partner PUBLISHED', 'Legacy DEPRECATED', 'Mobile CLOSED', 'Partner CLOSED']);
  });

  function plan(name: string, status: PlanStatus, order: number): Plan {
    return fakePlanV2({ id: `${name}-${status}-${order}`.toLowerCase(), name, status, order });
  }

  function respondWithPlans(plans: Plan[]) {
    httpTestingController
      .expectOne({
        method: 'GET',
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/plans?page=1&perPage=9999&statuses=PUBLISHED,CLOSED,DEPRECATED&fields=-flow`,
      })
      .flush({ data: plans, pagination: { page: 1, perPage: 9999, pageItemsCount: plans.length, totalCount: plans.length } });
  }
});
