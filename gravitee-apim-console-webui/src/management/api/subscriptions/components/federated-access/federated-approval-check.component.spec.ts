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
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { FederatedApprovalCheckComponent } from './federated-approval-check.component';

import { BrokerBasicAuthenticationRead, fakeSubscription, Subscription } from '../../../../../entities/management-api-v2';
import { GioTestingModule } from '../../../../../shared/testing';

describe('FederatedApprovalCheckComponent', () => {
  let fixture: ComponentFixture<FederatedApprovalCheckComponent>;

  const BROKER_READ: BrokerBasicAuthenticationRead = {
    messagingServiceId: 'service-1',
    msgVpnName: 'vpn-1',
    basicAuthentication: 'DISABLED',
    source: 'BROKER',
    readAt: new Date('2026-12-01T10:00:00Z'),
  };

  const init = (subscription: Partial<Subscription>, securityType: 'MTLS' | 'OAUTH2' = 'MTLS') => {
    TestBed.configureTestingModule({ imports: [FederatedApprovalCheckComponent, GioTestingModule] });
    fixture = TestBed.createComponent(FederatedApprovalCheckComponent);
    fixture.componentRef.setInput(
      'subscription',
      fakeSubscription({
        status: 'PENDING',
        plan: { id: 'plan', name: 'Plan', security: { type: securityType } },
        federatedMtlsCommonName: 'client',
        approvalBrokers: [BROKER_READ],
        ...subscription,
      }),
    );
    fixture.detectChanges();
  };
  const text = (testId: string): string | undefined =>
    fixture.nativeElement.querySelector(`[data-testid="${testId}"]`)?.textContent.replace(/\s+/g, ' ').trim();

  it('should show the client username and what to check first', () => {
    init({});
    expect(text('approval-check-client-username')).toEqual('client');
    expect(text('approval-check-reminder')).toContain(
      'Check with the broker administrator first that no client username equal to this CN exists on these Message VPNs',
    );
  });

  it('should show each Message VPN and that other brokers are not named', () => {
    init({ approvalBrokers: [BROKER_READ, { ...BROKER_READ, messagingServiceId: 'service-2', msgVpnName: 'vpn-2' }] });
    expect(text('approval-check-brokers')).toContain('vpn-1');
    expect(text('approval-check-brokers')).toContain('vpn-2');
    expect(text('approval-check-brokers')).toContain('Brokers that Gravitee cannot find in Solace Cloud are not named');
  });

  it('should show a value read from the broker and when it was read', () => {
    init({});
    expect(text('approval-check-brokers')).toContain('Basic authentication: disabled');
    expect(text('approval-check-brokers')).toContain('Read from the broker');
    expect(text('approval-check-brokers')).toContain('Dec 1, 2026');
    expect(text('approval-check-brokers')).not.toContain('Mission Control value');
    expect(text('approval-check-brokers')).not.toContain('ould not be loaded');
  });

  it('should show that basic authentication is enabled', () => {
    init({ approvalBrokers: [{ ...BROKER_READ, basicAuthentication: 'ENABLED' }] });
    expect(text('approval-check-brokers')).toContain('Basic authentication: enabled');
  });

  it('should say that a Mission Control value can be behind the broker', () => {
    init({ approvalBrokers: [{ ...BROKER_READ, source: 'MISSION_CONTROL' }] });
    expect(text('approval-check-brokers')).toContain('Mission Control value, can be several hours behind the broker');
    expect(text('approval-check-brokers')).not.toContain('Read from the broker');
  });

  it('should ask to check an old or Mission Control value in Broker Manager', () => {
    init({});
    expect(text('approval-check-reminder')).toContain(
      'If a basic authentication value is old or comes from Mission Control, check the setting in Broker Manager before approving',
    );
  });

  it.each<[string, Partial<BrokerBasicAuthenticationRead>, string]>([
    ['Message VPN', { msgVpnName: undefined }, 'Message VPN of service-1: could not be loaded'],
    ['value', { basicAuthentication: undefined }, 'Basic authentication: could not be loaded'],
    ['source', { source: undefined }, 'Source: could not be loaded'],
    ['time', { readAt: undefined }, 'Read time: could not be loaded'],
  ])('should say that the %s of a broker could not be loaded', (_, missing, message) => {
    init({ approvalBrokers: [{ ...BROKER_READ, ...missing }] });
    expect(text('approval-check-brokers')).toContain(message);
  });

  it.each<[string, Partial<Subscription>]>([
    ['the read failed', { approvalBrokers: undefined, unavailableFacts: ['APPROVAL_BROKERS'] }],
    ['the API returns none', { approvalBrokers: [] }],
  ])('should say that the Message VPNs could not be loaded when %s', (_, subscription) => {
    init(subscription);
    expect(text('approval-check-brokers')).toEqual('Could not be loaded');
  });

  it('should say that the client username could not be loaded', () => {
    init({ federatedMtlsCommonName: undefined });
    expect(text('approval-check-client-username')).toEqual('Could not be loaded');
  });

  it('should show why, since when and where a held approval waits', () => {
    init({
      approvalHold: {
        reason: 'Basic authentication is enabled',
        since: new Date('2026-12-02T10:00:00Z'),
        brokers: [
          { messagingServiceId: 'service-1', msgVpnName: 'vpn-held', message: 'Enabled on vpn-held' },
          { messagingServiceId: 'service-2', message: 'Not read' },
        ],
      },
    });
    const hold = text('approval-check-hold');
    expect(hold).toContain('Basic authentication is enabled');
    expect(hold).toContain('Dec 2, 2026');
    expect(hold).toContain('vpn-held: Enabled on vpn-held');
    expect(hold).toContain('Message VPN of service-2: could not be loaded. Not read');
  });

  it('should show a held recreation on an accepted subscription, without the approval reminder', () => {
    init({ status: 'ACCEPTED', approvalHold: { reason: 'Basic authentication is enabled', since: new Date('2026-12-02T10:00:00Z') } });
    expect(text('approval-check-hold')).toContain('Recreation on hold');
    expect(text('approval-check-hold')).toContain('Basic authentication is enabled');
    expect(text('approval-check-reminder')).toBeUndefined();
    expect(text('approval-check-brokers')).toBeUndefined();
  });

  it('should say that the hold of a recreation could not be loaded', () => {
    init({ status: 'ACCEPTED', unavailableFacts: ['APPROVAL_HOLD'] });
    expect(text('approval-check-hold')).toEqual('Whether the recreation is on hold could not be loaded');
  });

  it('should show no hold on a closed subscription', () => {
    init({ status: 'CLOSED', approvalHold: { reason: 'Basic authentication is enabled' } });
    expect(text('approval-check-hold')).toBeUndefined();
  });

  it('should show no hold on a subscription that is not held', () => {
    init({});
    expect(text('approval-check-hold')).toBeUndefined();
  });

  it('should say that the hold could not be loaded', () => {
    init({ unavailableFacts: ['APPROVAL_HOLD'] });
    expect(text('approval-check-hold')).toContain('could not be loaded');
  });

  it.each<[string, Partial<Subscription>, 'MTLS' | 'OAUTH2']>([
    ['an OAuth2 subscription', {}, 'OAUTH2'],
    ['an accepted subscription', { status: 'ACCEPTED' }, 'MTLS'],
  ])('should show nothing on %s', (_, subscription, securityType) => {
    init(subscription, securityType);
    expect(fixture.nativeElement.textContent.trim()).toEqual('');
  });
});
