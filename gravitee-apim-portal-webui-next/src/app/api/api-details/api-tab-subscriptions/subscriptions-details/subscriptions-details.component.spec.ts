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
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { HttpTestingController } from '@angular/common/http/testing';
import { Injectable } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatButtonHarness } from '@angular/material/button/testing';
import { By } from '@angular/platform-browser';
import { of } from 'rxjs/internal/observable/of';

import { SubscriptionsDetailsComponent } from './subscriptions-details.component';
import { ApiAccessComponent } from '../../../../../components/api-access/api-access.component';
import { ApiAccessHarness } from '../../../../../components/api-access/api-access.harness';
import { ConfirmDialogComponent } from '../../../../../components/confirm-dialog/confirm-dialog.component';
import { ConfirmDialogHarness } from '../../../../../components/confirm-dialog/confirm-dialog.harness';
import { SubscriptionInfoHarness } from '../../../../../components/subscription-info/subscription-info.harness';
import { Api } from '../../../../../entities/api/api';
import { fakeApi } from '../../../../../entities/api/api.fixtures';
import { PortalApiViewParam } from '../../../../../entities/api/portal-api-view-param';
import { Application } from '../../../../../entities/application/application';
import { fakeApplication } from '../../../../../entities/application/application.fixture';
import { Configuration } from '../../../../../entities/configuration/configuration';
import { UserApplicationPermissions } from '../../../../../entities/permission/permission';
import { fakeUserApiPermissions, fakeUserApplicationPermissions } from '../../../../../entities/permission/permission.fixtures';
import { Plan } from '../../../../../entities/plan/plan';
import { fakePlan, fakePlansResponse } from '../../../../../entities/plan/plan.fixture';
import { PlansResponse } from '../../../../../entities/plan/plans-response';
import {
  fakeSubscription,
  fakeSubscriptionResponse,
  Subscription,
  SubscriptionConsumerStatusEnum,
  SubscriptionsResponse,
  SubscriptionStatusEnum,
} from '../../../../../entities/subscription';
import { fakeSubscriptionConsumerConfiguration } from '../../../../../entities/subscription/subscription-consumer-configuration.fixture';
import { ConfigService } from '../../../../../services/config.service';
import { PortalNavigationItemsService } from '../../../../../services/portal-navigation-items.service';
import { AppTestingModule, TESTING_BASE_URL } from '../../../../../testing/app-testing.module';

describe('SubscriptionsDetailsComponent', () => {
  let fixture: ComponentFixture<SubscriptionsDetailsComponent>;
  let httpTestingController: HttpTestingController;
  let harnessLoader: HarnessLoader;
  let rootLoader: HarnessLoader;
  let searchNavigationItemsWithApisMock: jest.Mock;

  const API_ID = 'testApiId';
  const CONFIGURATION_KAFKA_SASL_MECHANISMS = ['PLAIN', 'SCRAM-SHA-256', 'SCRAM-SHA-512'];

  @Injectable()
  class CustomConfigurationServiceStub {
    get baseURL(): string {
      return TESTING_BASE_URL;
    }

    get configuration(): Configuration {
      return {
        portal: {
          apikeyHeader: 'X-My-Apikey',
          kafkaSaslMechanisms: CONFIGURATION_KAFKA_SASL_MECHANISMS,
        },
      };
    }
  }

  beforeEach(async () => {
    searchNavigationItemsWithApisMock = jest.fn().mockReturnValue(
      of({
        data: [
          {
            id: API_ID,
            name: 'API',
            version: '1',
            description: '',
            rootId: 'root-id',
            navItemId: 'nav-item-id',
          },
        ],
        metadata: {},
        links: {},
      }),
    );

    await TestBed.configureTestingModule({
      imports: [SubscriptionsDetailsComponent, ConfirmDialogComponent, AppTestingModule],
      providers: [
        {
          provide: ConfigService,
          useClass: CustomConfigurationServiceStub,
        },
        {
          provide: PortalNavigationItemsService,
          useValue: {
            searchNavigationItemsWithApis: (page: number, query: string, size: number) =>
              searchNavigationItemsWithApisMock(page, query, size),
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(SubscriptionsDetailsComponent);
    httpTestingController = TestBed.inject(HttpTestingController);
    harnessLoader = TestbedHarnessEnvironment.loader(fixture);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);

    fixture.componentInstance.subscriptionId = 'testSubscriptionId';
    fixture.componentInstance.apiId = 'testApiId';

    fixture.detectChanges();
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  describe('subscription pending', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'PENDING' }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    it('should show pending status ', async () => {
      expect(fixture.nativeElement.querySelector('.subscriptions-details__pending')).toBeDefined();
    });
  });

  describe('subscription closed', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'CLOSED' }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    it('should show pending status ', async () => {
      expect(fixture.nativeElement.querySelector('.subscriptions-details__closed')).toBeDefined();
    });
  });

  describe('subscription paused', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'PAUSED' }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    it('should show pending status ', async () => {
      expect(fixture.nativeElement.querySelector('.subscriptions-details__paused')).toBeDefined();
    });
  });

  describe('subscription rejected', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'REJECTED', reason: 'Quota exceeded for this application.' }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    it('should show pending status ', async () => {
      expect(fixture.nativeElement.querySelector('.subscriptions-details__rejected')).toBeDefined();
    });

    it('should show the rejection reason returned by the API', async () => {
      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);

      expect(await apiAccess.getRejectReason()).toEqual('Quota exceeded for this application.');
    });
  });

  describe('subscription on a push plan', () => {
    it.each`
      status        | statusLabel   | message
      ${'PENDING'}  | ${'Pending'}  | ${'Subscription in progress'}
      ${'REJECTED'} | ${'Rejected'} | ${'Subscription rejected'}
      ${'PAUSED'}   | ${'Paused'}   | ${'Subscription paused'}
      ${'CLOSED'}   | ${'Closed'}   | ${'Subscription closed'}
    `('should show the $status status instead of the API access', async ({ status, statusLabel, message }) => {
      initPushSubscription({ status });

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      const apiAccessText = await (await apiAccess.host()).text();
      expect(getSubscriptionInfoText()).toContain(statusLabel);
      expect(getSubscriptionInfoText()).not.toContain('Authentication:');
      expect(apiAccessText).toContain(message);
      expect(apiAccessText).not.toContain('Calling the API');
    });

    it('should show the status and the consumer configuration without the API access when accepted', async () => {
      initPushSubscription({ status: 'ACCEPTED', consumerConfiguration: fakeSubscriptionConsumerConfiguration() });

      expect(await harnessLoader.getHarnessOrNull(ApiAccessHarness)).toBeNull();
      expect(getSubscriptionInfoText()).toContain('Accepted');
      expect(getSubscriptionInfoText()).not.toContain('Authentication:');
      expect(fixture.nativeElement.querySelector('app-subscription-consumer-configuration')).not.toBeNull();
    });

    it('should show the rejection reason', async () => {
      initPushSubscription({ status: 'REJECTED', reason: 'Quota exceeded for this application.' });

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getRejectReason()).toEqual('Quota exceeded for this application.');
    });

    function getSubscriptionInfoText(): string {
      return fixture.nativeElement.querySelector('app-subscription-info').textContent;
    }

    function initPushSubscription(subscription: Partial<Subscription>): void {
      expectSubscriptionWithKeys(fakeSubscription(subscription));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse({ data: [fakePlan({ mode: 'PUSH', security: undefined })] }));
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      fixture.detectChanges();
    }
  });

  describe('subscription accepted', () => {
    const PLAN_ID = 'plan-id';
    const APP_ID = 'app-id';
    const APP_NAME = 'app-name';
    const API_KEY = 'my-api-key';

    beforeEach(() => {
      const subscription = fakeSubscription({ status: 'ACCEPTED', api: API_ID, plan: PLAN_ID });
      const subscriptionWithKeys = {
        ...subscription,
        keys: [{ key: API_KEY, id: '1', application: { id: APP_ID, name: APP_NAME } }],
      };
      expectSubscriptionWithKeys(subscriptionWithKeys);
      expectGetApiPermissions();
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
    });

    it('should show subscription details with Api Key', async () => {
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();

      const apiLink = fixture.nativeElement.querySelector('[data-testid="subscription-api-link"]');
      expect(apiLink).not.toBeNull();
      expect(apiLink.getAttribute('href')).toContain('/documentation/root-id');
      expect(apiLink.getAttribute('href')).toContain('selectedId=nav-item-id');

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getApiKey()).toStrictEqual(API_KEY);
      expect(await apiAccess.getBaseURL()).toStrictEqual('https://gw/entrypoint');
      expect(await apiAccess.getCommandLine()).toStrictEqual(`curl --header "X-My-Apikey: ${API_KEY}" https://gw/entrypoint`);
    });

    it('should reload subscription details when an API key is revoked', async () => {
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();

      const apiAccessDebugElement = fixture.debugElement.query(By.directive(ApiAccessComponent));
      const apiAccessComponent = apiAccessDebugElement.componentInstance as ApiAccessComponent;
      apiAccessComponent.apiKeyRevoked.emit();

      const refreshedApiKey = 'refreshed-api-key';
      expectSubscriptionWithKeys({
        ...fakeSubscription({ status: 'ACCEPTED', api: API_ID, plan: PLAN_ID }),
        keys: [{ key: refreshedApiKey, id: '2', application: { id: APP_ID, name: APP_NAME } }],
      });
      expectGetApiPermissions();
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getApiKey()).toStrictEqual(refreshedApiKey);
    });

    it('should show subscription details with Oauth2', async () => {
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'OAUTH2' })] }));
      fixture.detectChanges();

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getClientId()).toStrictEqual('zLgNDMUCbbCBDNnpBGb-WOV_lNrUlQlAlUiSditR9Es');
      expect(await apiAccess.getClientSecret()).toContain('***');
      await apiAccess.toggleClientSecretVisibility();
      expect(await apiAccess.getClientSecret()).toStrictEqual('3zEYOXPqqCyaq7os--Nf1-6jrHjL0AjumFz4CL78nwQ');
    });
  });

  describe('OAuth2 API access without API permissions', () => {
    const PLAN_ID = 'plan-id';
    const APP_ID = 'app-id';
    const APP_NAME = 'app-name';

    it('should show client credentials when application permissions are available', async () => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'ACCEPTED', api: API_ID, plan: PLAN_ID }));
      expectGetApiPermissions(undefined, false);
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }), fakeUserApplicationPermissions({ SUBSCRIPTION: ['U'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'OAUTH2' })] }));
      fixture.detectChanges();

      httpTestingController.expectNone(request => request.url === `${TESTING_BASE_URL}/apis/${API_ID}`);
      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getClientId()).toStrictEqual('zLgNDMUCbbCBDNnpBGb-WOV_lNrUlQlAlUiSditR9Es');
      expect(await apiAccess.getClientSecret()).toContain('***');
      await apiAccess.toggleClientSecretVisibility();
      expect(await apiAccess.getClientSecret()).toStrictEqual('3zEYOXPqqCyaq7os--Nf1-6jrHjL0AjumFz4CL78nwQ');
    });
  });

  describe('API key revoke permissions', () => {
    const PLAN_ID = 'plan-id';
    const APP_ID = 'app-id';
    const APP_NAME = 'app-name';
    const API_KEY = 'my-api-key';

    it('should allow API key revoke with API subscription update permission', async () => {
      expectAcceptedApiKeySubscription();
      expectGetApiPermissions(fakeUserApiPermissions({ SUBSCRIPTION: ['U'] }));
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();

      const apiAccessComponent = getApiAccessComponent();
      expect(apiAccessComponent.canManageApiKey).toBeTruthy();
    });

    it('should not allow API key revoke with only API subscription delete permission', async () => {
      expectAcceptedApiKeySubscription();
      expectGetApiPermissions(fakeUserApiPermissions({ SUBSCRIPTION: ['D'] }));
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();

      const apiAccessComponent = getApiAccessComponent();
      expect(apiAccessComponent.canManageApiKey).toBeFalsy();
    });

    it('should allow API key revoke with application subscription update permission when API permissions are unavailable', async () => {
      expectAcceptedApiKeySubscription();
      expectGetApiPermissions(undefined, false);
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }), fakeUserApplicationPermissions({ SUBSCRIPTION: ['U'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();

      const apiAccessComponent = getApiAccessComponent();
      expect(apiAccessComponent.canManageApiKey).toBeTruthy();
      expect(fixture.nativeElement.querySelector('[data-testid="subscription-api-link"]')).toBeNull();
      expect(fixture.nativeElement.querySelector('[data-testid="subscription-api-label"]')).not.toBeNull();
    });

    it('should allow API key revoke with API subscription update permission when application permissions are unavailable', async () => {
      expectAcceptedApiKeySubscription();
      expectGetApiPermissions(fakeUserApiPermissions({ SUBSCRIPTION: ['U'] }));
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }), undefined, false);
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();

      const apiAccessComponent = getApiAccessComponent();
      expect(apiAccessComponent.canManageApiKey).toBeTruthy();
    });

    it('should render error state when application permissions fail with non-404 error', async () => {
      expectAcceptedApiKeySubscription();
      expectGetApiPermissions(fakeUserApiPermissions({ SUBSCRIPTION: ['U'] }));
      httpTestingController
        .expectOne(`${TESTING_BASE_URL}/applications/99c6cbe6-eead-414d-86cb-e6eeadc14db3`)
        .flush(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      expectGetApplicationPermissions(undefined, true, 500);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.subscriptions-details__error')).not.toBeNull();
    });

    function expectAcceptedApiKeySubscription() {
      const subscription = fakeSubscription({ status: 'ACCEPTED', api: API_ID, plan: PLAN_ID });
      expectSubscriptionWithKeys({
        ...subscription,
        keys: [{ key: API_KEY, id: '1', application: { id: APP_ID, name: APP_NAME } }],
      });
    }
  });

  describe('with push plan', () => {
    const PLAN_ID = 'plan-id';
    const APP_ID = 'app-id';
    const APP_NAME = 'app-name';

    it.each`
      status        | expected
      ${'ACCEPTED'} | ${true}
      ${'PENDING'}  | ${true}
      ${'PAUSED'}   | ${true}
      ${'REJECTED'} | ${false}
      ${'CLOSED'}   | ${false}
    `('should show subscription configuration edition button according to plan', async ({ status, expected }) => {
      const subscription = fakeSubscription({
        api: API_ID,
        plan: PLAN_ID,
        status: status as SubscriptionStatusEnum,
        consumerConfiguration: fakeSubscriptionConsumerConfiguration(),
      });
      expectSubscriptionWithKeys(subscription);
      expectGetApiPermissions();
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, mode: 'PUSH', security: 'KEY_LESS' })] }));
      fixture.detectChanges();

      const button = await harnessLoader.getHarnessOrNull(MatButtonHarness.with({ selector: '.configuration__header__button' }));
      expect(!!button).toBe(expected);
    });
  });

  describe('subscription accepted for Native API', () => {
    const PLAN_ID = 'plan-id';
    const APP_ID = 'app-id';
    const APP_NAME = 'app-name';
    const API_KEY = 'my-api-key';
    const API_KEY_HASH = 'api-key-hash';

    beforeEach(() => {
      const subscription = fakeSubscription({ status: 'ACCEPTED', api: API_ID, plan: PLAN_ID });
      const subscriptionWithKeys = {
        ...subscription,
        keys: [{ key: API_KEY, id: '1', hash: API_KEY_HASH, application: { id: APP_ID, name: APP_NAME } }],
      };
      expectSubscriptionWithKeys(subscriptionWithKeys);
      expectGetApiPermissions();
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'], type: 'NATIVE' }));
      expectPlansList(fakePlansResponse({ data: [fakePlan({ id: PLAN_ID, security: 'API_KEY' })] }));
      fixture.detectChanges();
    });

    it('should show API Key hash as username', async () => {
      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getPlainConfig()).toContain(`username="${API_KEY_HASH}"`);
      expect(await apiAccess.getPlainConfig()).toContain(`password="${API_KEY}"`);
    });

    it('should show the api keys table', async () => {
      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getApiKey()).toStrictEqual(API_KEY);
    });
  });

  describe('When user does not have API Plan READ permission', () => {
    it('should still show API Key plan information', async () => {
      const PLAN_ID = 'plan-id';
      const APP_ID = 'app-id';
      const APP_NAME = 'app-name';
      const API_KEY = 'my-api-key';

      const subscription = fakeSubscription({ status: 'ACCEPTED', api: API_ID, plan: PLAN_ID });
      const subscriptionWithKeys = {
        ...subscription,
        keys: [{ key: API_KEY, id: '1', application: { id: APP_ID, name: APP_NAME } }],
      };
      expectSubscriptionWithKeys(subscriptionWithKeys);
      expectGetApiPermissions(fakeUserApiPermissions({ PLAN: [] }));
      expectSubscriptionList(fakeSubscriptionResponse({ metadata: { [PLAN_ID]: { securityType: 'API_KEY' } } }), API_ID);
      expectApplicationsList(fakeApplication({ id: APP_ID, name: APP_NAME }));
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
      fixture.detectChanges();

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getApiKey()).toStrictEqual(API_KEY);
      expect(await apiAccess.getBaseURL()).toStrictEqual('https://gw/entrypoint');
      expect(await apiAccess.getCommandLine()).toStrictEqual(`curl --header "X-My-Apikey: ${API_KEY}" https://gw/entrypoint`);
    });
  });

  describe('consumer status started', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ consumerStatus: SubscriptionConsumerStatusEnum.STARTED }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    it('should hide retry subscription button', async () => {
      const button = await harnessLoader.getHarnessOrNull(MatButtonHarness.with({ selector: '.retry-subscription-button' }));
      expect(button).toBeNull();
    });
  });

  describe('retry-subscription-button click', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ consumerStatus: SubscriptionConsumerStatusEnum.FAILURE }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    afterEach(() => {
      expectPostChangeConsumerStatus();
      expectSubscriptionWithKeys(fakeSubscription());
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    it('should call correct endpoints', async () => {
      const button = await harnessLoader.getHarnessOrNull(MatButtonHarness.with({ selector: '.retry-subscription-button' }));

      expect(button).not.toBeNull();

      await button?.click();
    });
  });

  describe('close subscription permission', () => {
    it('should hide the close button without application subscription delete permission', async () => {
      expectSubscriptionDetails(fakeSubscription({ status: 'ACCEPTED' }), fakeUserApplicationPermissions({ SUBSCRIPTION: ['C', 'R'] }));

      const subscriptionInfoHarness = await harnessLoader.getHarness(SubscriptionInfoHarness);
      expect(await subscriptionInfoHarness.getCloseButton()).toBeNull();
    });

    it.each<SubscriptionStatusEnum>(['ACCEPTED', 'PAUSED'])(
      'should show the close button for a %s subscription with application subscription delete permission',
      async status => {
        expectSubscriptionDetails(fakeSubscription({ status }), fakeUserApplicationPermissions({ SUBSCRIPTION: ['C', 'R', 'U', 'D'] }));

        const subscriptionInfoHarness = await harnessLoader.getHarness(SubscriptionInfoHarness);
        expect(await subscriptionInfoHarness.getCloseButton()).not.toBeNull();
      },
    );

    it.each<SubscriptionStatusEnum>(['PENDING', 'CLOSED', 'REJECTED'])(
      'should hide the close button for a %s subscription even with application subscription delete permission',
      async status => {
        expectSubscriptionDetails(fakeSubscription({ status }), fakeUserApplicationPermissions({ SUBSCRIPTION: ['C', 'R', 'U', 'D'] }));

        const subscriptionInfoHarness = await harnessLoader.getHarness(SubscriptionInfoHarness);
        expect(await subscriptionInfoHarness.getCloseButton()).toBeNull();
      },
    );

    it('should hide the close button when only the API grants subscription delete permission', async () => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'ACCEPTED' }));
      expectGetApiPermissions(fakeUserApiPermissions({ PLAN: ['R'], SUBSCRIPTION: ['C', 'R', 'U', 'D'] }));
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication(), fakeUserApplicationPermissions({ SUBSCRIPTION: ['C', 'R'] }));
      expectGetApi(fakeApi({ id: API_ID }));

      const subscriptionInfoHarness = await harnessLoader.getHarness(SubscriptionInfoHarness);
      expect(await subscriptionInfoHarness.getCloseButton()).toBeNull();
    });

    it('should hide the close button when application permissions are unavailable', async () => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'ACCEPTED' }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication(), undefined, false);
      expectGetApi(fakeApi({ id: API_ID }));

      const subscriptionInfoHarness = await harnessLoader.getHarness(SubscriptionInfoHarness);
      expect(await subscriptionInfoHarness.getCloseButton()).toBeNull();
    });
  });

  describe('close-subscription-button click', () => {
    const url = `${TESTING_BASE_URL}/subscriptions/testSubscriptionId/_close`;
    const closePermissions = fakeUserApplicationPermissions({ SUBSCRIPTION: ['C', 'R', 'U', 'D'] });
    let subscriptionInfoHarness: SubscriptionInfoHarness;

    beforeEach(async () => {
      expectSubscriptionDetails(fakeSubscription({ status: 'ACCEPTED' }), closePermissions);
      subscriptionInfoHarness = await harnessLoader.getHarness(SubscriptionInfoHarness);
    });

    it('should close subscription when popup is confirmed', async () => {
      await confirmClose();

      httpTestingController.expectOne(url).flush(null);

      expectSubscriptionDetails(fakeSubscription({ status: 'CLOSED' }), closePermissions);
      expect(getCloseError()).toBeNull();
    });

    it('should not close subscription when popup is denied', async () => {
      const button = await subscriptionInfoHarness.getCloseButton();
      expect(button).not.toBeNull();
      await button?.click();

      const confirmDialog = await closeConfirmDialog();
      expect(confirmDialog).not.toBeNull();
      await confirmDialog!.cancel();

      httpTestingController.expectNone(url);
    });

    it('should show an inline error and keep the subscription details when close is forbidden', async () => {
      await confirmClose();

      httpTestingController
        .expectOne(url)
        .flush(
          { errors: [{ code: 'errors.forbidden', message: 'You do not have sufficient rights to access this resource', status: '403' }] },
          { status: 403, statusText: 'Forbidden' },
        );
      fixture.detectChanges();

      await expectCloseErrorWithSubscriptionStillAccepted();
    });

    it('should show why the close was refused', async () => {
      await confirmClose();

      httpTestingController.expectOne(url).flush(
        {
          errors: [
            {
              code: 'errors.validation',
              message: 'The subscription cannot be withdrawn while its approval is in progress',
              status: '400',
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
      fixture.detectChanges();

      await expectCloseErrorWithSubscriptionStillAccepted();
      expect(getCloseErrorDetail()?.textContent).toContain('The subscription cannot be withdrawn while its approval is in progress');
    });

    it('should show no refusal reason when close fails on the server', async () => {
      await confirmClose();

      httpTestingController.expectOne(url).flush(null, { status: 500, statusText: 'Internal Server Error' });
      fixture.detectChanges();

      expect(getCloseErrorDetail()).toBeNull();
    });

    it('should show an inline error and keep the subscription details when close fails on the server', async () => {
      await confirmClose();

      httpTestingController.expectOne(url).flush(null, { status: 500, statusText: 'Internal Server Error' });
      fixture.detectChanges();

      await expectCloseErrorWithSubscriptionStillAccepted();
    });

    it('should clear the inline error when close is attempted again and succeeds', async () => {
      await confirmClose();
      httpTestingController.expectOne(url).flush(null, { status: 500, statusText: 'Internal Server Error' });
      fixture.detectChanges();
      expect(getCloseError()).not.toBeNull();

      await confirmClose();
      httpTestingController.expectOne(url).flush(null);
      expectSubscriptionDetails(fakeSubscription({ status: 'CLOSED' }), closePermissions);
      fixture.detectChanges();

      expect(getCloseError()).toBeNull();
    });

    it('should clear the inline error when the subscription details are reloaded after an API key change', async () => {
      await confirmClose();
      httpTestingController.expectOne(url).flush(null, { status: 500, statusText: 'Internal Server Error' });
      fixture.detectChanges();
      expect(getCloseError()).not.toBeNull();

      getApiAccessComponent().apiKeyRevoked.emit();
      expectSubscriptionDetails(fakeSubscription({ status: 'ACCEPTED' }), closePermissions);
      fixture.detectChanges();

      expect(getCloseError()).toBeNull();
    });

    async function confirmClose(): Promise<void> {
      const button = await subscriptionInfoHarness.getCloseButton();
      expect(button).not.toBeNull();
      await button!.click();

      const confirmDialog = await closeConfirmDialog();
      expect(confirmDialog).not.toBeNull();
      await confirmDialog!.confirm();
    }

    async function closeConfirmDialog(): Promise<ConfirmDialogHarness | null> {
      return await rootLoader.getHarnessOrNull(ConfirmDialogHarness);
    }

    function getCloseErrorDetail(): HTMLElement | null {
      return fixture.nativeElement.querySelector('[data-testid="close-subscription-error-detail"]');
    }

    function getCloseError(): HTMLElement | null {
      return fixture.nativeElement.querySelector('[data-testid="close-subscription-error"]');
    }

    async function expectCloseErrorWithSubscriptionStillAccepted(): Promise<void> {
      const closeError = getCloseError();
      expect(closeError).not.toBeNull();
      expect(closeError!.getAttribute('role')).toEqual('alert');
      expect(closeError!.textContent).toContain('The subscription could not be closed.');

      httpTestingController.expectNone(
        `${TESTING_BASE_URL}/subscriptions/testSubscriptionId?include=keys&include=consumerConfiguration&include=apiProduct`,
      );
      expect(fixture.nativeElement.querySelector('.subscriptions-details__error')).toBeNull();
      expect(fixture.nativeElement.querySelector('app-subscription-info').textContent).toContain('Accepted');
      expect(await subscriptionInfoHarness.getCloseButton()).not.toBeNull();
    }
  });

  describe('consumer status stopped', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ consumerStatus: SubscriptionConsumerStatusEnum.STOPPED }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID }));
    });

    it('should hide retry subscription button', async () => {
      const button = await harnessLoader.getHarnessOrNull(MatButtonHarness.with({ selector: '.retry-subscription-button' }));
      expect(button).toBeNull();
    });
  });

  function expectSubscriptionDetails(subscription: Subscription, applicationPermissions: UserApplicationPermissions) {
    expectSubscriptionWithKeys(subscription);
    expectGetApiPermissions();
    expectPlansList(fakePlansResponse());
    expectApplicationsList(fakeApplication(), applicationPermissions);
    expectGetApi(fakeApi({ id: API_ID }));
  }

  function expectSubscriptionWithKeys(subscriptionResponse: Subscription = fakeSubscription()) {
    httpTestingController
      .expectOne(`${TESTING_BASE_URL}/subscriptions/testSubscriptionId?include=keys&include=consumerConfiguration&include=apiProduct`)
      .flush(subscriptionResponse);
  }

  function expectSubscriptionList(subscriptionResponse: SubscriptionsResponse = fakeSubscriptionResponse(), apiId: string) {
    httpTestingController.expectOne(`${TESTING_BASE_URL}/subscriptions?apiIds=${apiId}`).flush(subscriptionResponse);
  }

  function expectPlansList(plansResponse: PlansResponse = fakePlansResponse(), apiName = 'API name from metadata') {
    const firstPlan = plansResponse.data?.[0];
    const metadata = {
      [fakeSubscription().plan]: {
        name: firstPlan?.name,
        securityType: firstPlan?.security,
        planMode: firstPlan?.mode,
        usageConfiguration: firstPlan?.usage_configuration,
      },
      [API_ID]: {
        name: apiName,
      },
      ...(firstPlan?.id
        ? {
            [firstPlan.id]: {
              name: firstPlan.name,
              securityType: firstPlan.security,
              planMode: firstPlan.mode,
              usageConfiguration: firstPlan.usage_configuration,
            },
          }
        : {}),
    };
    expectSubscriptionList(fakeSubscriptionResponse({ metadata }), API_ID);
  }

  function expectApplicationsList(
    applicationsResponse: Application = fakeApplication(),
    applicationPermissions = fakeUserApplicationPermissions(),
    hasApplicationAccess = true,
    applicationPermissionsErrorStatus?: number,
  ) {
    httpTestingController.expectOne(`${TESTING_BASE_URL}/applications/99c6cbe6-eead-414d-86cb-e6eeadc14db3`).flush(applicationsResponse);
    expectGetApplicationPermissions(applicationPermissions, hasApplicationAccess, applicationPermissionsErrorStatus);
  }

  function expectGetApi(api: Api = fakeApi()) {
    httpTestingController
      .expectOne(request => {
        return (
          request.url === `${TESTING_BASE_URL}/apis/${api.id}` &&
          request.params.get(PortalApiViewParam.QUERY_PARAM_NAME) === PortalApiViewParam.DOCUMENTATION
        );
      })
      .flush(api);
  }

  function expectGetApiPermissions(permissions = fakeUserApiPermissions({ PLAN: ['R'] }), hasDocumentationAccess = true) {
    const req = httpTestingController.expectOne(
      request =>
        request.url === `${TESTING_BASE_URL}/permissions` &&
        request.params.get('apiId') === API_ID &&
        request.params.get(PortalApiViewParam.QUERY_PARAM_NAME) === PortalApiViewParam.DOCUMENTATION,
    );
    if (hasDocumentationAccess) {
      req.flush(permissions);
    } else {
      req.flush(null, { status: 404, statusText: 'Not Found' });
    }
  }

  function expectGetApplicationPermissions(
    permissions = fakeUserApplicationPermissions(),
    hasApplicationAccess = true,
    errorStatus?: number,
  ) {
    const req = httpTestingController.expectOne(
      request =>
        request.url === `${TESTING_BASE_URL}/permissions` && request.params.get('applicationId') === '99c6cbe6-eead-414d-86cb-e6eeadc14db3',
    );
    if (errorStatus) {
      req.flush(null, { status: errorStatus, statusText: 'Error' });
    } else if (hasApplicationAccess) {
      req.flush(permissions);
    } else {
      req.flush(null, { status: 404, statusText: 'Not Found' });
    }
  }

  function getApiAccessComponent(): ApiAccessComponent {
    return fixture.debugElement.query(By.directive(ApiAccessComponent)).componentInstance as ApiAccessComponent;
  }

  describe('when documentation view is unavailable', () => {
    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'ACCEPTED' }));
      expectGetApiPermissions(undefined, false);
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
    });

    it('should still render subscription details instead of generic error state', async () => {
      fixture.detectChanges();

      const errorMessage = fixture.nativeElement.querySelector('.subscriptions-details__error');
      expect(errorMessage).toBeNull();
      expect(fixture.nativeElement.querySelector('[data-testid="subscription-api-link"]')).toBeNull();
      expect(fixture.nativeElement.querySelector('[data-testid="subscription-api-label"]')).not.toBeNull();
      expect(fixture.nativeElement.querySelector('app-api-access')).toBeNull();
    });
  });

  describe('when the API is not readable', () => {
    it.each`
      status        | plan                                     | message
      ${'PENDING'}  | ${{ security: 'OAUTH2' }}                | ${'Subscription in progress'}
      ${'PAUSED'}   | ${{ security: 'JWT' }}                   | ${'Subscription paused'}
      ${'CLOSED'}   | ${{ security: 'MTLS' }}                  | ${'Subscription closed'}
      ${'REJECTED'} | ${{ security: 'OAUTH2' }}                | ${'Subscription rejected'}
      ${'REJECTED'} | ${{ security: undefined, mode: 'PUSH' }} | ${'Subscription rejected'}
    `('should still show the message of a $status subscription ($plan)', async ({ status, plan, message }) => {
      initWithoutApi({ status }, plan);

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await (await apiAccess.host()).text()).toContain(message);
    });

    it('should still show the rejection reason', async () => {
      initWithoutApi({ status: 'REJECTED', reason: 'Quota exceeded for this application.' }, { security: 'OAUTH2' });

      const apiAccess = await harnessLoader.getHarness(ApiAccessHarness);
      expect(await apiAccess.getRejectReason()).toEqual('Quota exceeded for this application.');
    });

    it.each`
      plan
      ${{ security: 'MTLS' }}
      ${{ security: undefined, mode: 'PUSH' }}
    `('should not show the API access of an accepted subscription ($plan)', async ({ plan }) => {
      initWithoutApi({ status: 'ACCEPTED' }, plan);

      expect(await harnessLoader.getHarnessOrNull(ApiAccessHarness)).toBeNull();
    });

    function initWithoutApi(subscription: Partial<Subscription>, plan: Partial<Plan>): void {
      expectSubscriptionWithKeys(fakeSubscription(subscription));
      expectGetApiPermissions(undefined, false);
      expectPlansList(fakePlansResponse({ data: [fakePlan(plan)] }));
      expectApplicationsList(fakeApplication());
      fixture.detectChanges();
    }
  });

  describe('when documentation and api details are unavailable', () => {
    const metadataApiName = 'API from subscription metadata';

    beforeEach(() => {
      expectSubscriptionWithKeys(fakeSubscription({ status: 'ACCEPTED' }));
      expectGetApiPermissions(undefined, false);
      expectPlansList(fakePlansResponse(), metadataApiName);
      expectApplicationsList(fakeApplication());
    });

    it('should render API name from subscription metadata as plain text', async () => {
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('[data-testid="subscription-api-link"]')).toBeNull();
      const apiLabel = fixture.nativeElement.querySelector('[data-testid="subscription-api-label"]');
      expect(apiLabel).not.toBeNull();
      expect(apiLabel.textContent?.trim()).toStrictEqual(metadataApiName);
    });
  });

  describe('when documentation is available but navigation target cannot be resolved', () => {
    beforeEach(() => {
      searchNavigationItemsWithApisMock.mockReturnValue(of({ data: [], metadata: {}, links: {} }));
      expectSubscriptionWithKeys(fakeSubscription({ status: 'ACCEPTED' }));
      expectGetApiPermissions();
      expectPlansList(fakePlansResponse());
      expectApplicationsList(fakeApplication());
      expectGetApi(fakeApi({ id: API_ID, entrypoints: ['https://gw/entrypoint'] }));
    });

    it('should render API label without clickable link', async () => {
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('[data-testid="subscription-api-link"]')).toBeNull();
      expect(fixture.nativeElement.querySelector('[data-testid="subscription-api-label"]')).not.toBeNull();
    });
  });

  function expectPostChangeConsumerStatus() {
    const url = `${TESTING_BASE_URL}/subscriptions/testSubscriptionId/_resumeFailure`;
    httpTestingController.expectOne(url).flush(fakeSubscription());
  }
});
