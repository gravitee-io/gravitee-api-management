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

import { provideHttpClient, withInterceptorsFromDi } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatIconTestingModule } from '@angular/material/icon/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { of, firstValueFrom } from 'rxjs';
import { HarnessLoader } from '@angular/cdk/testing';
import { MatDialog } from '@angular/material/dialog';
import moment from 'moment';

import { WebhookLogsComponent } from './webhook-logs.component';
import { WebhookLogsHarness } from './webhook-logs.harness';
import { WebhookSettingsDialogComponent } from './components/webhook-settings-dialog/webhook-settings-dialog.component';
import { WebhookSettingsDialogHarness } from './components/webhook-settings-dialog/webhook-settings-dialog.harness';
import { fakeWebhookLogsResponse, fakeWebhookLog } from './webhook-logs.fixture';
import { WebhookLogsResponse } from './models/webhook-logs.models';

import { ApiV4, ConnectionLog, ApiSubscriptionsResponse, Subscription } from '../../../../entities/management-api-v2';
import { Constants } from '../../../../entities/Constants';
import { CONSTANTS_TESTING, GioTestingModule } from '../../../../shared/testing';
import { fakeConnectionLog } from '../../../../entities/management-api-v2/log/connectionLog.fixture';
import { GioTestingPermissionProvider } from '../../../../shared/components/gio-permission/gio-permission.service';

const API_ID = 'api-test-id';
const defaultApi = {
  id: API_ID,
  analytics: { enabled: true, logging: { mode: { endpoint: true } } },
  definitionVersion: 'V4',
} as ApiV4;
const FAKE_NOW_MS = new Date('2023-10-05T00:00:00.000Z').getTime();
const DEFAULT_FROM_MS = FAKE_NOW_MS - 5 * 60 * 1000;
const DEFAULT_LOGS_TIME = { from: DEFAULT_FROM_MS, to: FAKE_NOW_MS };

describe('WebhookLogsComponent', () => {
  let fixture: ComponentFixture<WebhookLogsComponent>;
  let harness: WebhookLogsHarness;
  let routerNavigateSpy: jest.SpyInstance;
  let httpTestingController: HttpTestingController;
  let activatedRoute: ActivatedRoute;
  let rootLoader: HarnessLoader;
  let dateNowSpy: jest.SpyInstance;
  let momentNowSpy: jest.SpyInstance;

  const setupComponent = async (options?: {
    queryParams?: Record<string, string | undefined>;
    api?: ApiV4;
    permissions?: string[];
    expectedInitialSearch?: { discarded?: boolean };
  }) => {
    const {
      queryParams = {},
      api = defaultApi,
      permissions = ['api-log-r', 'api-definition-r', 'api-definition-u'],
      expectedInitialSearch = {},
    } = options ?? {};

    TestBed.configureTestingModule({
      imports: [WebhookLogsComponent, WebhookSettingsDialogComponent, NoopAnimationsModule, MatIconTestingModule, GioTestingModule],
      providers: [
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              params: { apiId: API_ID },
              queryParams: queryParams,
              queryParamMap: convertToParamMap(queryParams),
            },
            params: of({ apiId: API_ID }),
            queryParams: of(queryParams),
          },
        },
        { provide: Constants, useValue: CONSTANTS_TESTING },
        { provide: GioTestingPermissionProvider, useValue: permissions },
        provideHttpClient(withInterceptorsFromDi()),
        provideHttpClientTesting(),
      ],
    });

    await TestBed.compileComponents();

    fixture = TestBed.createComponent(WebhookLogsComponent);
    httpTestingController = TestBed.inject(HttpTestingController);
    activatedRoute = TestBed.inject(ActivatedRoute);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);
    const router = TestBed.inject(Router);
    routerNavigateSpy = jest.spyOn(router, 'navigate').mockResolvedValue(true as any);

    fixture.detectChanges();

    expectApi(api || defaultApi);

    expectSubscriptions();
    expectWebhookLogs(3, { ...DEFAULT_LOGS_TIME, ...expectedInitialSearch });

    await fixture.whenStable();
    fixture.detectChanges();
    await fixture.whenStable();
    harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, WebhookLogsHarness);
  };

  function expectApi(api: ApiV4) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env?.v2BaseURL}/apis/${API_ID}`,
        method: 'GET',
      })
      .flush(api);
  }

  function expectSubscriptions() {
    const mockSubscriptions: ApiSubscriptionsResponse = {
      data: [
        {
          id: 'sub-1',
          consumerConfiguration: {
            entrypointId: 'webhook',
            entrypointConfiguration: {
              callbackUrl: 'https://webhook.site/test-1',
            },
          },
        } as Subscription,
        {
          id: 'sub-2',
          consumerConfiguration: {
            entrypointId: 'webhook',
            entrypointConfiguration: {
              callbackUrl: 'https://webhook.site/test-2',
            },
          },
        } as Subscription,
      ],
      pagination: {
        page: 1,
        perPage: 1000,
        pageCount: 1,
        pageItemsCount: 2,
        totalCount: 2,
      },
    };

    httpTestingController
      .expectOne(req => {
        const baseUrl = `${CONSTANTS_TESTING.env?.v2BaseURL}/apis/${API_ID}/subscriptions`;
        return (
          req.method === 'GET' &&
          req.url === baseUrl &&
          req.params.get('page') === '1' &&
          req.params.get('perPage') === '1000' &&
          req.params.get('statuses') === 'ACCEPTED,PENDING,PAUSED'
        );
      })
      .flush(mockSubscriptions);
  }

  function expectWebhookLogs(
    total: number = 3,
    param: {
      page?: number;
      perPage?: number;
      statuses?: string;
      discarded?: boolean;
      applicationIds?: string;
      callbackUrls?: string;
      from?: number;
      to?: number;
    } = {},
  ) {
    const page = param.page ?? 1;
    const perPage = param.perPage ?? 10;
    const itemsInPage = total < perPage ? total : perPage;

    const webhookLogsResponse = fakeWebhookLogsResponse();
    const mockConnectionLogs: ConnectionLog[] = [];
    for (let i = 0; i < itemsInPage; i++) {
      const webhookLog = webhookLogsResponse.data[i] || webhookLogsResponse.data[0];
      const additionalMetrics: { [key: string]: string } = {};
      if (webhookLog.additionalMetrics) {
        Object.entries(webhookLog.additionalMetrics).forEach(([key, value]) => {
          if (value !== null && value !== undefined) {
            additionalMetrics[key] = String(value);
          }
        });
      }

      mockConnectionLogs.push(
        fakeConnectionLog({
          apiId: webhookLog.apiId,
          requestId: webhookLog.requestId,
          timestamp: webhookLog.timestamp,
          method: webhookLog.method,
          status: webhookLog.status,
          application: webhookLog.application,
          plan: webhookLog.plan,
          requestEnded: webhookLog.requestEnded,
          gatewayResponseTime: webhookLog.gatewayResponseTime,
          uri: webhookLog.uri,
          endpoint: webhookLog.endpoint,
          message: webhookLog.message,
          errorKey: webhookLog.errorKey,
          errorComponentName: webhookLog.errorComponentName,
          errorComponentType: webhookLog.errorComponentType,
          warnings: webhookLog.warnings,
          additionalMetrics: Object.keys(additionalMetrics).length > 0 ? additionalMetrics : undefined,
        }),
      );
    }

    const baseUrl = `${CONSTANTS_TESTING.env?.v2BaseURL}/apis/${API_ID}/logs/messages`;

    // Use match instead of expectOne to handle multiple matching requests
    const matchingRequests = httpTestingController.match(req => {
      // Check base URL and method
      if (req.method !== 'GET' || !req.url.startsWith(baseUrl)) {
        return false;
      }

      if (req.params.get('page') !== String(page)) return false;
      if (req.params.get('perPage') !== String(perPage)) return false;
      if (req.params.get('connectorId') !== 'webhook') return false;
      if (req.params.get('connectorType') !== 'entrypoint') return false;
      if (req.params.get('operation') !== 'subscribe') return false;

      const hasFrom = req.params.get('from') !== null;
      const hasTo = req.params.get('to') !== null;
      if (param.from !== undefined && !hasFrom) return false;
      if (param.from === undefined && hasFrom) return false;
      if (param.from !== undefined && req.params.get('from') !== String(param.from)) return false;
      if (param.to !== undefined && !hasTo) return false;
      if (param.to === undefined && hasTo) return false;
      if (param.to !== undefined && req.params.get('to') !== String(param.to)) return false;

      // Parse additional parameters in format: additional=fieldName;value1,value2
      const additionalParams = req.params.getAll('additional') || [];
      const additionalMap = new Map<string, string>();
      additionalParams.forEach(param => {
        const [fieldName, values] = param.split(';', 2);
        if (fieldName && values) {
          additionalMap.set(fieldName.trim(), values.trim());
        }
      });

      if (param.statuses) {
        const expectedValue = param.statuses;
        const actualValue = additionalMap.get('int_webhook_resp-status');
        if (!actualValue || actualValue !== expectedValue) return false;
      } else {
        if (additionalMap.has('int_webhook_resp-status')) return false;
      }

      if (param.discarded) {
        if (additionalMap.get('bool_webhook_discarded') !== 'true') return false;
      } else {
        if (additionalMap.has('bool_webhook_discarded')) return false;
      }

      if (param.applicationIds) {
        const expectedValue = param.applicationIds;
        const actualValue = additionalMap.get('keyword_webhook_app-id');
        if (!actualValue || actualValue !== expectedValue) return false;
      } else {
        if (additionalMap.has('keyword_webhook_app-id')) return false;
      }

      if (param.callbackUrls) {
        const expectedValue = param.callbackUrls;
        const actualValue = additionalMap.get('string_webhook_url');
        if (!actualValue || actualValue !== expectedValue) return false;
      } else {
        if (additionalMap.has('string_webhook_url')) return false;
      }

      if (!param.statuses && !param.discarded && !param.applicationIds && !param.callbackUrls) {
        if (additionalMap.size > 0) return false;
      }

      return true;
    });

    matchingRequests.forEach(request => {
      if (!request.cancelled) {
        request.flush({
          data: mockConnectionLogs,
          pagination: {
            totalCount: total,
            page: page,
            perPage: perPage,
            pageCount: Math.ceil(total / perPage),
            pageItemsCount: itemsInPage,
          },
        });
      }
    });
    fixture.detectChanges();
  }

  beforeEach(() => {
    dateNowSpy = jest.spyOn(Date, 'now').mockReturnValue(FAKE_NOW_MS);
    momentNowSpy = jest.spyOn(moment, 'now').mockReturnValue(FAKE_NOW_MS);
  });

  afterEach(() => {
    httpTestingController?.verify();
    routerNavigateSpy?.mockRestore();
    dateNowSpy?.mockRestore();
    momentNowSpy?.mockRestore();
  });

  it('should default Period to Last 5 Minutes and send a bounded from/to', async () => {
    await setupComponent();

    expect(routerNavigateSpy).toHaveBeenCalledWith(
      ['.'],
      expect.objectContaining({
        queryParams: expect.objectContaining({
          period: '-5m',
        }),
      }),
    );
  });

  it('should render demo logs and navigate to the details page when clicking the details action', async () => {
    await setupComponent();

    await fixture.whenStable();
    fixture.detectChanges();

    const logsListHarness = await harness.getLogsList();
    expect(logsListHarness).not.toBeNull();
    expect(await logsListHarness!.countRows()).toBe(3);

    await logsListHarness!.clickDetailsButtonAtRow(0);
    await fixture.whenStable();

    expect(routerNavigateSpy).toHaveBeenCalled();
    const detailsCall = routerNavigateSpy.mock.calls.find(call => Array.isArray(call[0]) && call[0][0] === './' && call[0][1] === 'req-1');
    expect(detailsCall).toBeDefined();
    expect(detailsCall![0]).toEqual(['./', 'req-1']);
    expect(detailsCall![1]).toEqual(
      expect.objectContaining({
        relativeTo: activatedRoute,
        state: expect.objectContaining({
          webhookLog: expect.objectContaining({
            requestId: 'req-1',
            apiId: 'api-mock',
            status: 500,
          }),
        }),
      }),
    );
  });

  it('should filter logs when quick filters change', async () => {
    await setupComponent();

    await fixture.whenStable();
    fixture.detectChanges();

    const logsListHarness = await harness.getLogsList();
    expect(await logsListHarness!.countRows()).toBe(3);

    httpTestingController.verify();

    fixture.componentInstance.onFiltersChanged({ statuses: [500] });
    fixture.detectChanges();

    expectWebhookLogs(3, { page: 1, perPage: 10, statuses: '500' });

    await fixture.whenStable();
    fixture.detectChanges();

    expect(await logsListHarness!.countRows()).toBe(3);
  });

  describe('Discarded filter', () => {
    const flushMessageLogsSearch = () => {
      const request = httpTestingController.expectOne(
        req => req.method === 'GET' && req.url === `${CONSTANTS_TESTING.env?.v2BaseURL}/apis/${API_ID}/logs/messages`,
      );
      request.flush({ data: [], pagination: { totalCount: 0, page: 1, perPage: 10, pageCount: 0, pageItemsCount: 0 } });
      return request.request.params;
    };

    it('should search only discarded entries when the page opens with discarded=true in the URL', async () => {
      await setupComponent({ queryParams: { discarded: 'true' }, expectedInitialSearch: { discarded: true } });

      expect(fixture.componentInstance.quickFiltersInitialValues.discarded).toBe(true);
    });

    it('should search only discarded entries when Discarded is the only status selected', async () => {
      await setupComponent();

      fixture.componentInstance.onFiltersChanged({ discarded: true });
      const params = flushMessageLogsSearch();

      expect(params.getAll('additional')).toEqual(['bool_webhook_discarded;true']);
      expect(params.getAll('anyAdditional')).toBeNull();
      expect(routerNavigateSpy).toHaveBeenLastCalledWith(
        ['.'],
        expect.objectContaining({ queryParams: expect.objectContaining({ discarded: 'true', statuses: null }) }),
      );
    });

    it('should search discarded entries or the selected status codes when both are selected', async () => {
      await setupComponent();

      fixture.componentInstance.onFiltersChanged({ statuses: [500, 502], discarded: true });
      const params = flushMessageLogsSearch();

      expect(params.getAll('additional')).toBeNull();
      expect(params.getAll('anyAdditional')).toEqual(['int_webhook_resp-status;500,502', 'bool_webhook_discarded;true']);
    });

    it('should keep application filters ANDed when Discarded and status codes are selected', async () => {
      await setupComponent();

      fixture.componentInstance.onFiltersChanged({
        statuses: [500],
        discarded: true,
        applications: [{ value: 'app-1', label: 'App 1' }],
      });
      const params = flushMessageLogsSearch();

      expect(params.getAll('additional')).toEqual(['keyword_webhook_app-id;app-1']);
      expect(params.getAll('anyAdditional')).toEqual(['int_webhook_resp-status;500', 'bool_webhook_discarded;true']);
    });
  });

  it('should open the settings dialog when clicking the Configure Webhook Reporting button', async () => {
    await setupComponent();

    await harness.clickConfigureReporting();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const dialog = await rootLoader.getHarness(WebhookSettingsDialogHarness);
    expect(dialog).not.toBeNull();
  });

  it.each([
    [['api-log-r']],
    [['api-log-r', 'api-definition-r']],
    [['api-log-r', 'api-definition-u']],
    [['api-log-r', 'api-gateway_definition-u']],
  ])('should hide the Configure Webhook Reporting button without definition read and update (%s)', async (permissions: string[]) => {
    await setupComponent({ permissions });

    expect(await harness.hasConfigureReportingButton()).toBe(false);
  });

  it.each([[['api-log-r', 'api-definition-r', 'api-definition-u']], [['api-log-r', 'api-definition-r', 'api-gateway_definition-u']]])(
    'should show the Configure Webhook Reporting button with definition read and update (%s)',
    async (permissions: string[]) => {
      await setupComponent({ permissions });

      expect(await harness.hasConfigureReportingButton()).toBe(true);
    },
  );

  it('should not open the settings dialog from the query parameter without definition read and update', async () => {
    await setupComponent({ queryParams: { openSettings: 'true' }, permissions: ['api-log-r'] });

    expect(TestBed.inject(MatDialog).openDialogs).toHaveLength(0);
  });

  it('should open the settings dialog from the query parameter with definition read and update', async () => {
    await setupComponent({ queryParams: { openSettings: 'true' } });

    expect(TestBed.inject(MatDialog).openDialogs).toHaveLength(1);
  });

  it('should re-fetch API after settings dialog is saved and pass updated data to the next dialog open', async () => {
    // API with webhook logging initially disabled
    const disabledWebhookApi = {
      ...defaultApi,
      listeners: [
        {
          type: 'SUBSCRIPTION',
          entrypoints: [{ type: 'webhook', configuration: { logging: { enabled: false } } }],
        },
      ],
    } as ApiV4;
    await setupComponent({ api: disabledWebhookApi });

    const updatedApi = {
      ...disabledWebhookApi,
      listeners: [
        {
          type: 'SUBSCRIPTION',
          entrypoints: [{ type: 'webhook', configuration: { logging: { enabled: true } } }],
        },
      ],
    } as ApiV4;

    // Open the real settings dialog
    await harness.clickConfigureReporting();
    fixture.detectChanges();
    await fixture.whenStable();

    // Simulate a successful save by closing the dialog with { saved: true }
    const matDialog = TestBed.inject(MatDialog);
    matDialog.openDialogs[0].close({ saved: true });
    fixture.detectChanges();

    // Drain Zone.js tasks so that afterClosed() emits and triggers loadApi() + loadWebhookLogs()
    await fixture.whenStable();

    // Handle the GET request triggered by loadApi() after dialog close
    httpTestingController.expectOne({ url: `${CONSTANTS_TESTING.env?.v2BaseURL}/apis/${API_ID}`, method: 'GET' }).flush(updatedApi);

    // Also handle the loadWebhookLogs request triggered alongside the refresh
    expectWebhookLogs(3, DEFAULT_LOGS_TIME);

    fixture.detectChanges();
    await fixture.whenStable();

    // Open the dialog a second time — it must receive the updated (re-fetched) API.
    // Spy directly on the component's injected dialog instance to ensure we intercept the right object.
    const componentDialog = (fixture.componentInstance as any)['dialog'];
    const openSpy = jest.spyOn(componentDialog, 'open').mockReturnValue({ afterClosed: () => of(undefined) } as any);
    fixture.componentInstance.openSettingsDialog();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(openSpy).toHaveBeenCalledWith(
      WebhookSettingsDialogComponent,
      expect.objectContaining({
        data: expect.objectContaining({
          api: expect.objectContaining({
            listeners: expect.arrayContaining([
              expect.objectContaining({
                entrypoints: expect.arrayContaining([
                  expect.objectContaining({ configuration: expect.objectContaining({ logging: { enabled: true } }) }),
                ]),
              }),
            ]),
          }),
        }),
      }),
    );
  });

  it('should show the reporting disabled banner when entrypoint logging is disabled', async () => {
    const disabledApi = {
      ...defaultApi,
      listeners: [
        {
          type: 'SUBSCRIPTION',
          entrypoints: [
            {
              type: 'webhook',
              configuration: {
                logging: {
                  enabled: false,
                },
              },
            },
          ],
        },
      ],
    } as ApiV4;

    await setupComponent({ api: disabledApi });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('reporting-disabled-banner')).not.toBeNull();
  });

  describe('addApplicationNameToLogs', () => {
    it('should enrich logs with application names when application ID exists but name is missing', async () => {
      await setupComponent();

      const logsWithoutNames = fakeWebhookLogsResponse({
        data: [
          fakeWebhookLog({
            application: {
              id: 'app-1',
              apiKeyMode: 'UNSPECIFIED',
            },
          }),
          fakeWebhookLog({
            application: {
              id: 'app-2',
              apiKeyMode: 'UNSPECIFIED',
            },
          }),
        ],
      });

      const mockApplications = {
        data: [
          { id: 'app-1', name: 'Application One' },
          { id: 'app-2', name: 'Application Two' },
        ],
        pagination: { page: 1, perPage: 10, pageCount: 1, pageItemsCount: 2, totalCount: 2 },
      };

      const component = fixture.componentInstance;
      const resultObservable = (component as any).addApplicationNameToLogs(logsWithoutNames);

      const resultPromise = firstValueFrom(resultObservable);

      await new Promise(resolve => setTimeout(resolve, 0));

      const matchingRequests = httpTestingController.match(req => {
        const ids = req.params.getAll('ids');
        return (
          req.method === 'GET' &&
          req.url.includes(`${CONSTANTS_TESTING.env?.baseURL}/applications/_paged`) &&
          ids.includes('app-1') &&
          ids.includes('app-2')
        );
      });

      expect(matchingRequests.length).toBeGreaterThan(0);
      matchingRequests[0].flush(mockApplications);

      const result = (await resultPromise) as WebhookLogsResponse;

      expect(result.data[0].application?.name).toBe('Application One');
      expect(result.data[1].application?.name).toBe('Application Two');
    });

    it('should not enrich logs when application names already exist', async () => {
      await setupComponent();

      const logsWithNames = fakeWebhookLogsResponse({
        data: [
          fakeWebhookLog({
            application: {
              id: 'app-1',
              name: 'Existing Name',
              apiKeyMode: 'UNSPECIFIED',
            },
          }),
        ],
      });

      const component = fixture.componentInstance;
      const result = (await firstValueFrom((component as any).addApplicationNameToLogs(logsWithNames))) as WebhookLogsResponse;

      httpTestingController.expectNone(req => req.url.includes('/applications/_paged'));

      expect(result.data[0].application?.name).toBe('Existing Name');
    });

    it('should not enrich logs when no applications are present', async () => {
      await setupComponent();

      httpTestingController.verify();

      const baseLog = fakeWebhookLog();
      const { 'keyword_webhook_app-id': _, ...metricsWithoutAppId } = baseLog.additionalMetrics || {};

      const logsWithoutApps = fakeWebhookLogsResponse({
        data: [
          fakeWebhookLog({
            application: undefined,
            additionalMetrics: metricsWithoutAppId as any,
          }),
        ],
      });

      const component = fixture.componentInstance;
      const result = (await firstValueFrom((component as any).addApplicationNameToLogs(logsWithoutApps))) as WebhookLogsResponse;

      httpTestingController.expectNone(req => req.url.includes('/applications/_paged'));

      expect(result.data[0].application).toBeUndefined();
    });

    it('should enrich logs using additionalMetrics when application object is missing', async () => {
      await setupComponent();

      const logsWithAppIdInMetrics = fakeWebhookLogsResponse({
        data: [
          fakeWebhookLog({
            application: undefined,
            additionalMetrics: {
              'keyword_webhook_app-id': 'app-3',
            } as any,
          }),
        ],
      });

      const mockApplications = {
        data: [{ id: 'app-3', name: 'Application From Metrics' }],
        pagination: { page: 1, perPage: 10, pageCount: 1, pageItemsCount: 1, totalCount: 1 },
      };

      const component = fixture.componentInstance;
      const resultObservable = (component as any).addApplicationNameToLogs(logsWithAppIdInMetrics);

      const resultPromise = firstValueFrom(resultObservable);

      await new Promise(resolve => setTimeout(resolve, 0));

      const matchingRequests = httpTestingController.match(req => {
        const ids = req.params.getAll('ids');
        return req.method === 'GET' && req.url.includes(`${CONSTANTS_TESTING.env?.baseURL}/applications/_paged`) && ids.includes('app-3');
      });

      expect(matchingRequests.length).toBeGreaterThan(0);
      matchingRequests[0].flush(mockApplications);

      const result = (await resultPromise) as WebhookLogsResponse;

      expect(result.data[0].application?.id).toBe('app-3');
      expect(result.data[0].application?.name).toBe('Application From Metrics');
      expect(result.data[0].application?.apiKeyMode).toBe('UNSPECIFIED');
    });

    it('should return logs unchanged when application service fails', async () => {
      await setupComponent();

      const logsWithoutNames = fakeWebhookLogsResponse({
        data: [
          fakeWebhookLog({
            application: {
              id: 'app-1',
              apiKeyMode: 'UNSPECIFIED',
            },
          }),
        ],
      });

      const component = fixture.componentInstance;
      const resultObservable = (component as any).addApplicationNameToLogs(logsWithoutNames);

      const resultPromise = firstValueFrom(resultObservable);

      await new Promise(resolve => setTimeout(resolve, 0));

      const matchingRequests = httpTestingController.match(req => {
        return req.method === 'GET' && req.url.includes(`${CONSTANTS_TESTING.env?.baseURL}/applications/_paged`);
      });

      expect(matchingRequests.length).toBeGreaterThan(0);
      matchingRequests[0].error(new ErrorEvent('Network error'), { status: 500 });

      const result = (await resultPromise) as WebhookLogsResponse;

      expect(result.data[0].application?.id).toBe('app-1');
      expect(result.data[0].application?.name).toBeUndefined();
    });
  });
});
