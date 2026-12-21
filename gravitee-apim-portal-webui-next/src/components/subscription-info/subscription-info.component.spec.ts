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
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { SubscriptionInfoComponent } from './subscription-info.component';
import { SubscriptionInfoHarness } from './subscription-info.harness';
import { Api } from '../../entities/api/api';
import { PlanSecurityEnum } from '../../entities/plan/plan';
import { Subscription } from '../../entities/subscription';
import { ApiDocumentationNavigationTarget } from '../../services/portal-navigation-items.service';

describe('SubscriptionInfoComponent', () => {
  let component: SubscriptionInfoComponent;
  let fixture: ComponentFixture<SubscriptionInfoComponent>;
  let harness: SubscriptionInfoHarness;

  const init = async (
    subscription: Subscription | undefined,
    options?: {
      api?: Api;
      apiName?: string;
      documentationNavigationTarget?: ApiDocumentationNavigationTarget;
      canClose?: boolean;
      planSecurity?: PlanSecurityEnum;
    },
  ) => {
    await TestBed.configureTestingModule({
      imports: [SubscriptionInfoComponent],
      providers: [provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(SubscriptionInfoComponent);
    component = fixture.componentInstance;
    component.subscription = subscription;
    component.planSecurity = options?.planSecurity;
    component.api = options?.api;
    component.apiName = options?.apiName;
    component.documentationNavigationTarget = options?.documentationNavigationTarget;
    if (options?.canClose !== undefined) {
      fixture.componentRef.setInput('canClose', options.canClose);
    }
    harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, SubscriptionInfoHarness);
    fixture.detectChanges();
  };

  const getApiLink = (): HTMLAnchorElement | null => fixture.nativeElement.querySelector('[data-testid="subscription-api-link"]');
  const getApiLabel = (): HTMLSpanElement | null => fixture.nativeElement.querySelector('[data-testid="subscription-api-label"]');

  it('should create', async () => {
    await init({ status: 'ACCEPTED' } as Subscription);
    expect(component).toBeTruthy();
  });

  describe('status of a keyless plan', () => {
    it('should show the status when there is a subscription', async () => {
      await init({ status: 'PENDING' } as Subscription, { planSecurity: 'KEY_LESS' });

      expect(fixture.nativeElement.textContent).toContain('Status:');
      expect(fixture.nativeElement.textContent).toContain('Pending');
    });

    it('should not show the status without a subscription', async () => {
      await init(undefined, { planSecurity: 'KEY_LESS' });

      expect(fixture.nativeElement.textContent).not.toContain('Status:');
    });
  });

  describe('closeSubscription', () => {
    it('should emit closeSubscription event when close button is clicked', async () => {
      await init({ status: 'ACCEPTED' } as Subscription, { canClose: true });

      const spy = jest.spyOn(component.closeSubscription, 'emit');
      await harness.closeSubscription();

      expect(spy).toHaveBeenCalled();
    });

    it('should show close button when subscription status is ACCEPTED and the user can close it', async () => {
      await init({ status: 'ACCEPTED' } as Subscription, { canClose: true });

      expect(await harness.getCloseButton()).toBeTruthy();
    });

    it('should show close button when subscription status is PAUSED and the user can close it', async () => {
      await init({ status: 'PAUSED' } as Subscription, { canClose: true });

      expect(await harness.getCloseButton()).toBeTruthy();
    });

    it('should NOT show close button when subscription status is ACCEPTED but the user cannot close it', async () => {
      await init({ status: 'ACCEPTED' } as Subscription, { canClose: false });

      expect(await harness.getCloseButton()).toBeFalsy();
    });

    it('should NOT show close button when subscription status is PAUSED but the user cannot close it', async () => {
      await init({ status: 'PAUSED' } as Subscription, { canClose: false });

      expect(await harness.getCloseButton()).toBeFalsy();
    });

    it('should NOT show close button when the close permission is not provided', async () => {
      await init({ status: 'ACCEPTED' } as Subscription);

      expect(await harness.getCloseButton()).toBeFalsy();
    });

    it('should NOT show close button when subscription status is PENDING', async () => {
      await init({ status: 'PENDING' } as Subscription, { canClose: true });

      expect(await harness.getCloseButton()).toBeFalsy();
    });

    it('should NOT show close button when subscription status is REJECTED', async () => {
      await init({ status: 'REJECTED' } as Subscription, { canClose: true });

      expect(await harness.getCloseButton()).toBeFalsy();
    });

    it('should NOT show close button when subscription status is CLOSED', async () => {
      await init({ status: 'CLOSED' } as Subscription, { canClose: true });

      expect(await harness.getCloseButton()).toBeFalsy();
    });
  });

  describe('federated mTLS subscription', () => {
    const federated = (fields: Partial<Subscription>): Subscription =>
      ({ status: 'ACCEPTED', federatedMtlsCommonName: 'consumer-app-01', ...fields }) as Subscription;
    const text = (testId: string): string | undefined =>
      fixture.nativeElement.querySelector(`[data-testid="${testId}"]`)?.textContent?.replace(/\s+/g, ' ').trim();

    it('should show the client username taken from the certificate', async () => {
      await init(federated({}));

      expect(text('subscription-client-username')).toContain('consumer-app-01');
    });

    it('should show no client username without a federated mTLS common name', async () => {
      await init({ status: 'ACCEPTED' } as Subscription);

      expect(text('subscription-client-username')).toBeUndefined();
    });

    it.each([
      ['PENDING_APPROVAL', 'Pending approval'],
      ['APPROVED', 'Approved (not live yet)'],
      ['GRANTED', 'Granted'],
      ['ERROR', 'Error'],
      ['NOT_FOUND', 'Not found in Solace'],
      ['REJECTED', 'Rejected in Solace'],
      ['REVOKED', 'Revoked in Solace'],
      ['UNKNOWN', 'Unknown'],
    ])('should show the %s Solace access status as "%s"', async (status, label) => {
      await init(federated({ providerAccess: { status } as Subscription['providerAccess'] }));

      expect(text('subscription-provider-access-status')).toEqual(label);
    });

    it('should tell what to do when the subscription has no valid certificate', async () => {
      await init(federated({ certificateFlag: { type: 'NO_VALID_CERTIFICATE' } }));

      expect(text('subscription-no-valid-certificate')).toContain('No valid certificate');
      expect(text('subscription-no-valid-certificate')).toContain('consumer-app-01');
      expect(text('subscription-no-active-certificate')).toBeUndefined();
    });

    it('should tell until when the broker accepts a certificate no longer active in Gravitee', async () => {
      await init(federated({ certificateFlag: { type: 'NO_ACTIVE_CERTIFICATE_IN_GRAVITEE', brokerAcceptsUntil: '2027-03-01T00:00:00Z' } }));

      expect(text('subscription-no-active-certificate')).toContain('No active certificate in Gravitee');
      expect(text('subscription-no-active-certificate')).toContain('2027');
      expect(text('subscription-no-valid-certificate')).toBeUndefined();
    });

    it('should not tell an expiry the broker did not give for a certificate no longer active in Gravitee', async () => {
      await init(federated({ certificateFlag: { type: 'NO_ACTIVE_CERTIFICATE_IN_GRAVITEE' } }));

      expect(text('subscription-no-active-certificate')).toContain('The broker still accepts the last certificate.');
      expect(text('subscription-no-active-certificate')).toContain('consumer-app-01');
      expect(text('subscription-no-active-certificate')).not.toContain('until');
    });

    it('should tell to ask the API publisher when the access is not found in Solace', async () => {
      await init(federated({ providerAccess: { status: 'NOT_FOUND' } }));

      expect(text('subscription-not-found-in-solace')).toContain('API publisher');
    });

    it('should show the Solace access of a paused subscription', async () => {
      await init(federated({ status: 'PAUSED', providerAccess: { status: 'NOT_FOUND' } }));

      expect(text('subscription-provider-access-status')).toEqual('Not found in Solace');
      expect(text('subscription-not-found-in-solace')).toContain('API publisher');
    });

    it.each(['PENDING', 'CLOSED', 'REJECTED'])('should show no Solace access on a %s subscription', async status => {
      await init(federated({ status: status as Subscription['status'], providerAccess: { status: 'NOT_FOUND' } }));

      expect(text('subscription-provider-access-status')).toBeUndefined();
      expect(text('subscription-not-found-in-solace')).toBeUndefined();
    });

    it('should show no access banner while the access is granted', async () => {
      await init(federated({ providerAccess: { status: 'GRANTED' } }));

      expect(text('subscription-not-found-in-solace')).toBeUndefined();
      expect(text('subscription-waiting-for-broker-check')).toBeUndefined();
    });

    it('should say the approval waits for a broker check while it is held', async () => {
      await init(federated({ status: 'PENDING', approvalHold: { since: '2026-12-19T08:00:00Z' } }));

      expect(text('subscription-waiting-for-broker-check')).toContain('Waiting for a broker check');
      expect(text('subscription-waiting-for-broker-check')).toContain('Waiting since Dec 19, 2026');
    });

    it('should not say since when a held approval waits without a date', async () => {
      await init(federated({ status: 'PENDING', approvalHold: {} }));

      expect(text('subscription-waiting-for-broker-check')).not.toContain('Waiting since');
    });

    it('should show the close button on a pending federated mTLS subscription the user can close', async () => {
      await init(federated({ status: 'PENDING' }), { canClose: true });

      expect(await harness.getCloseButton()).toBeTruthy();
    });

    it('should NOT show the close button on a pending federated mTLS subscription the user cannot close', async () => {
      await init(federated({ status: 'PENDING' }), { canClose: false });

      expect(await harness.getCloseButton()).toBeFalsy();
    });
  });

  describe('api link visibility', () => {
    const api: Api = { id: 'api-id', name: 'My API' } as Api;
    const documentationNavigationTarget: ApiDocumentationNavigationTarget = { rootId: 'root-id', navItemId: 'nav-item-id' };

    it('should render API as clickable link when API details and documentation target are available', async () => {
      await init({ status: 'ACCEPTED' } as Subscription, { api, documentationNavigationTarget });

      expect(getApiLink()).toBeTruthy();
      expect(getApiLink()?.textContent?.trim()).toStrictEqual('My API');
      expect(getApiLink()?.getAttribute('href')).toContain('/documentation/root-id');
      expect(getApiLink()?.getAttribute('href')).toContain('selectedId=nav-item-id');
      expect(getApiLabel()).toBeNull();
    });

    it('should render API metadata name as plain text when documentation target is missing', async () => {
      await init({ status: 'ACCEPTED' } as Subscription, { api });

      expect(getApiLink()).toBeNull();
      expect(getApiLabel()).toBeTruthy();
      expect(getApiLabel()?.textContent?.trim()).toStrictEqual('My API');
    });

    it('should render API metadata name as plain text when api details are missing', async () => {
      await init({ status: 'ACCEPTED' } as Subscription, { apiName: 'API from metadata' });

      expect(getApiLink()).toBeNull();
      expect(getApiLabel()).toBeTruthy();
      expect(getApiLabel()?.textContent?.trim()).toStrictEqual('API from metadata');
    });

    it('should prefer api.name over apiName fallback', async () => {
      await init({ status: 'ACCEPTED' } as Subscription, { api, apiName: 'API from metadata', documentationNavigationTarget });

      expect(getApiLink()).toBeTruthy();
      expect(getApiLink()?.textContent?.trim()).toStrictEqual('My API');
      expect(getApiLabel()).toBeNull();
    });
  });
});
