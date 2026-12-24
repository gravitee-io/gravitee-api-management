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

import { FederatedAccessComponent } from './federated-access.component';

import { fakeSubscription, Subscription } from '../../../../../entities/management-api-v2';
import { GioTestingModule } from '../../../../../shared/testing';

describe('FederatedAccessComponent', () => {
  let fixture: ComponentFixture<FederatedAccessComponent>;

  const init = (subscription: Partial<Subscription>, securityType: 'MTLS' | 'OAUTH2' = 'MTLS') => {
    TestBed.configureTestingModule({ imports: [FederatedAccessComponent, GioTestingModule] });
    fixture = TestBed.createComponent(FederatedAccessComponent);
    fixture.componentRef.setInput(
      'subscription',
      fakeSubscription({ metadata: {}, plan: { id: 'plan', name: 'Plan', security: { type: securityType } }, ...subscription }),
    );
    fixture.detectChanges();
  };
  const text = (testId: string): string | undefined =>
    fixture.nativeElement.querySelector(`[data-testid="${testId}"]`)?.textContent.replace(/\s+/g, ' ').trim();

  it.each([
    ['PENDING_APPROVAL', 'Pending approval'],
    ['APPROVED', 'Approved (not live yet)'],
    ['GRANTED', 'Granted'],
    ['ERROR', 'Error'],
    ['NOT_FOUND', 'Not found in Solace'],
    ['REJECTED', 'Rejected in Solace'],
    ['REVOKED', 'Revoked in Solace'],
    ['UNKNOWN', 'Unknown'],
  ] as const)('should show the %s access as "%s"', (status, label) => {
    init({ providerAccess: { status, lastReadAt: new Date('2026-12-01T10:00:00Z') } });
    expect(text('federated-access-status')).toContain(label);
    expect(text('federated-access-last-read')).toContain('Dec 1, 2026');
  });

  it('should say that nothing was read yet', () => {
    init({ providerAccess: undefined }, 'OAUTH2');
    expect(text('federated-access-status')).toEqual('Not read yet');
    expect(text('federated-access-last-read')).toEqual('Never');
  });

  it('should say that the access could not be loaded, not that nothing was read', () => {
    init({ providerAccess: undefined, unavailableFacts: ['PROVIDER_ACCESS'] });
    expect(text('federated-access-status')).toEqual('Could not be loaded');
    expect(text('federated-access-last-read')).toEqual('Could not be loaded');
  });

  it('should show the last known status and the message when the read failed', () => {
    init({ providerAccess: { status: 'UNKNOWN', lastKnownStatus: 'GRANTED', message: 'Agent offline' } });
    expect(text('federated-access-status')).toContain('Last known: Granted');
    expect(text('federated-access-status')).toContain('Agent offline');
  });

  it('should show the certificates and a confirmed client username', () => {
    init({
      federatedCertificates: [
        { subject: 'CN=client', issuer: 'CN=ca', notBefore: new Date('2026-01-01T10:00:00Z'), notAfter: new Date('2027-01-01T10:00:00Z') },
      ],
      federatedMtlsCommonName: 'client',
      federatedMtlsCommonNameConfirmed: true,
    });
    const certificates = text('federated-access-certificates');
    expect(certificates).toContain('CN=client');
    expect(certificates).toContain('CN=ca');
    expect(certificates).toContain('Jan 1, 2026');
    expect(certificates).toContain('Jan 1, 2027');
    expect(text('federated-access-client-username')).toEqual('client (confirmed by Solace)');
  });

  it('should say that the client username is not confirmed yet', () => {
    init({ federatedMtlsCommonName: 'client', federatedMtlsCommonNameConfirmed: false });
    expect(text('federated-access-client-username')).toEqual('client (not confirmed by Solace yet)');
  });

  it('should say that no client username is recorded yet', () => {
    init({ federatedMtlsCommonName: undefined });
    expect(text('federated-access-client-username')).toEqual('Not confirmed by Solace yet');
  });

  it('should tell certificates that could not be loaded from no certificate', () => {
    init({ unavailableFacts: ['FEDERATED_CERTIFICATES'] });
    expect(text('federated-access-certificates')).toEqual('Could not be loaded');
  });

  it('should say that there is no certificate', () => {
    init({ federatedCertificates: [] });
    expect(text('federated-access-certificates')).toEqual('No certificate');
  });

  it('should not show certificate facts on an OAuth2 subscription', () => {
    init({ providerAccess: { status: 'GRANTED' } }, 'OAUTH2');
    expect(text('federated-access-certificates')).toBeUndefined();
    expect(text('federated-access-client-username')).toBeUndefined();
  });

  it.each<[string, Partial<Subscription>]>([
    ['No valid certificate', { certificateFlag: { type: 'NO_VALID_CERTIFICATE' } }],
    ['No active certificate in Gravitee', { certificateFlag: { type: 'NO_ACTIVE_CERTIFICATE_IN_GRAVITEE' } }],
    ['Certificate check could not be loaded', { unavailableFacts: ['CERTIFICATE_FLAG'] }],
    ['Not found in Solace', { providerAccess: { status: 'NOT_FOUND' } }],
    ['Approved, but not live after', { providerAccess: { status: 'APPROVED', approvalOverdue: true, statusSince: new Date() } }],
    [
      'Live access on a closed subscription',
      { status: 'CLOSED', providerAccess: { status: 'GRANTED', liveAccessOnClosedSince: new Date() } },
    ],
    ['Closed with an old agent', { status: 'CLOSED', metadata: { closedWithOldAgent: 'true' } }],
    ['Closed in Gravitee only', { status: 'CLOSED', metadata: { closedInGraviteeOnly: 'true' } }],
    ['Paused: broker access still live', { status: 'PAUSED', brokerAccessStillLive: true }],
    ['Rejected or revoked in Solace before upgrade', { endedBeforeUpgrade: true }],
  ])('should flag "%s"', (label, subscription) => {
    init(subscription);
    expect(text('federated-access-flags')).toContain(label);
  });

  it('should say until when the broker accepts a certificate that is no longer active in Gravitee', () => {
    init({ certificateFlag: { type: 'NO_ACTIVE_CERTIFICATE_IN_GRAVITEE', brokerAcceptsUntil: new Date('2027-03-01T10:00:00Z') } });
    expect(text('federated-access-flags')).toContain('Mar 1, 2027');
  });

  it('should say how long an approved access has been waiting', () => {
    init({
      providerAccess: { status: 'APPROVED', approvalOverdue: true, statusSince: new Date(Date.now() - 3 * 60 * 60 * 1000) },
    });
    expect(text('federated-access-flags')).toContain('3 hours');
  });

  const refusedAt = new Date('2026-12-20T10:00:00Z');
  const expiredCloseRefused: Partial<Subscription> = {
    status: 'ACCEPTED',
    endingAt: new Date('2026-12-20T09:00:00Z'),
    metadata: { expiredCloseRefusedSince: `${refusedAt.getTime()}`, expiredCloseRefusal: 'the agent is offline' },
  };

  it('should say why an expired subscription still has its access in Solace', () => {
    init(expiredCloseRefused);
    expect(text('federated-access-flags')).toContain('Expired: Solace access still live');
    expect(text('federated-access-flags')).toContain('the agent is offline');
    expect(text('federated-access-flags')).toContain('Dec 20, 2026');
  });

  it('should flag an expired subscription when the refusal has no reason', () => {
    init({ ...expiredCloseRefused, metadata: { expiredCloseRefusedSince: `${refusedAt.getTime()}` } });
    expect(text('federated-access-flags')).toContain('Expired: Solace access still live');
    expect(text('federated-access-flags')).not.toContain('undefined');
  });

  it('should flag a refusal recorded at the very end date', () => {
    init({ ...expiredCloseRefused, endingAt: refusedAt });
    expect(text('federated-access-flags')).toContain('Expired: Solace access still live');
  });

  it.each<[string, Partial<Subscription>]>([
    ['is closed', { status: 'CLOSED' }],
    ['got a later end date', { endingAt: new Date('2027-01-20T09:00:00Z') }],
    ['no longer has an end date', { endingAt: null }],
    ['had no close refused', { metadata: {} }],
  ])('should not flag an expiry when the subscription %s', (_, change) => {
    init({ ...expiredCloseRefused, ...change });
    expect(text('federated-access-flags')).toBeUndefined();
  });

  it('should show no flag on a healthy subscription', () => {
    init({ providerAccess: { status: 'GRANTED' } });
    expect(text('federated-access-flags')).toBeUndefined();
  });
});
