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
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatButtonHarness } from '@angular/material/button/testing';
import { MatDialogHarness } from '@angular/material/dialog/testing';
import { MatInputHarness } from '@angular/material/input/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, Router } from '@angular/router';
import moment from 'moment';

import { SolaceIntegrationStateComponent } from './solace-integration-state.component';

import { ApiIntegration, AsyncJobStatus, IntegrationAgentState, IntegrationHealth } from '../../integrations.model';
import { fakeIntegration } from '../../../../entities/integrations/integration.fixture';
import { SnackBarService } from '../../../../services-ngx/snack-bar.service';
import { GioPermissionService } from '../../../../shared/components/gio-permission/gio-permission.service';
import { GioRoleService } from '../../../../shared/components/gio-role/gio-role.service';
import { CONSTANTS_TESTING, GioTestingModule } from '../../../../shared/testing';

const hoursAgo = (hours: number): string => moment().subtract(hours, 'hours').toISOString();
const none = { count: 0 };

const fakeHealth = (attributes: Partial<IntegrationHealth> = {}): IntegrationHealth => ({
  federatedMtlsSubscriptions: 0,
  error: none,
  unknown: none,
  notFound: none,
  approvalOverdue: none,
  heldApprovals: none,
  liveAccessOnClosed: none,
  expiredStillLive: none,
  unreadAccessRequests: none,
  plansNotFound: [],
  accessesLeftToRemove: [],
  reservedCns: [],
  reservedElsewhere: 0,
  unavailableFacts: [],
  ...attributes,
});

describe('SolaceIntegrationStateComponent', () => {
  let fixture: ComponentFixture<SolaceIntegrationStateComponent>;
  let http: HttpTestingController;

  const solace = (attributes: Partial<ApiIntegration> = {}): ApiIntegration =>
    fakeIntegration({ id: 'int', provider: 'solace', agentState: { mtlsSupported: true }, ...attributes }) as ApiIntegration;
  const withState = (agentState: IntegrationAgentState): ApiIntegration => solace({ agentState });
  const healthRequest = () => http.expectOne(`${CONSTANTS_TESTING.env.v2BaseURL}/integrations/int/health`);
  const text = (testId: string): string | undefined =>
    // A space at the end of each block, as the user sees them on their own lines
    fixture.nativeElement
      .querySelector(`[data-testid="${testId}"]`)
      ?.innerHTML.replace(/<!--[^]*?-->/g, '')
      .replace(/<\/(div|li)>/g, ' ')
      .replace(/<[^>]+>/g, '')
      .replace(/\s+/g, ' ')
      .trim();
  const links = (testId: string): string[] =>
    [...fixture.nativeElement.querySelectorAll(`[data-testid="${testId}"] a`)].map(a => a.getAttribute('href'));

  beforeEach(async () => {
    TestBed.configureTestingModule({
      imports: [SolaceIntegrationStateComponent, NoopAnimationsModule, GioTestingModule],
      providers: [
        {
          provide: ActivatedRoute,
          useFactory: () => {
            let route = TestBed.inject(Router).routerState.root;
            while (route.firstChild) {
              route = route.firstChild;
            }
            return route;
          },
        },
      ],
    });
    // Nested as in the console, as the links are relative
    const router = TestBed.inject(Router);
    router.resetConfig([
      {
        path: ':envHrid',
        children: [{ path: 'integrations', children: [{ path: ':integrationId', children: [{ path: '', children: [] }] }] }],
      },
    ]);
    await router.navigateByUrl('/env/integrations/int');
  });

  const create = (integration?: ApiIntegration) => {
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SolaceIntegrationStateComponent);
    fixture.componentRef.setInput('integrationId', 'int');
    fixture.componentRef.setInput('integration', integration);
    fixture.detectChanges();
  };
  const init = (integration: ApiIntegration | undefined, health: IntegrationHealth | null) => {
    create(integration);
    healthRequest().flush(health);
    fixture.detectChanges();
  };
  const initWithFailedHealth = (integration?: ApiIntegration) => {
    create(integration);
    healthRequest().flush({ message: 'boom' }, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();
  };

  afterEach(() => http.verify());

  it('should show the agent state before the health is read', () => {
    create(solace());

    expect(text('solace-mtls')).toBe('Supported');
    expect(text('solace-subscriptions')).toBe('Loading…');
    healthRequest().flush(fakeHealth());
  });

  it('should say that nothing is stuck', () => {
    init(solace({ reservedPrefixClientIds: [], reservedPrefixClientIdCount: 0 }), fakeHealth({ federatedMtlsSubscriptions: 4 }));

    expect(text('solace-agent-problems')).toBe('None');
    expect(text('solace-held-since')).toBe('Not held');
    expect(text('solace-could-not-sync-since')).toBe('No');
    expect(text('solace-oldest-read')).toBe('No status read yet');
    expect(text('solace-default-plan-types')).toBe('Not reported by the agent');
    expect(text('solace-plans-not-found')).toBe('None');
    expect(text('solace-mtls-subscriptions')).toBe('4');
    for (const count of ['error', 'unknown', 'not-found', 'approval-overdue', 'live-on-closed', 'unread', 'held-approvals']) {
      expect(text(`solace-${count}`)).toBe('None');
    }
    expect(text('solace-left-to-remove')).toBe('None');
    expect(text('solace-certificate-only')).toBe('No product read by the agent yet');
    expect(text('solace-reserved-cns')).toBe('None');
    expect(text('solace-reserved-elsewhere')).toBe('0');
    expect(text('solace-reserved-prefix')).toBe('None');
  });

  describe('agent', () => {
    it('should say that the agent does not support mTLS', () => {
      init(withState({ mtlsSupported: false }), fakeHealth());

      expect(text('solace-mtls')).toBe('Not supported');
    });

    it('should say that the agent reported nothing', () => {
      init(solace({ agentState: undefined }), fakeHealth());

      expect(text('solace-mtls')).toBe('Not reported by the agent');
      expect(text('solace-agent-problems')).toBe('None');
    });

    it.each<[IntegrationAgentState, string]>([
      [
        { held: true, holdReason: 'ORGANIZATION_UNREADABLE', holdMessage: 'Organization unreadable: give access' },
        'Organization unreadable: give access',
      ],
      [{ held: true, holdReason: 'ORGANIZATION_MISMATCH' }, 'Organization mismatch'],
      [{ held: true, holdReason: 'ORGANIZATION_UNREADABLE' }, 'Organization unreadable'],
      [{ agentUpgradeRequired: true }, 'Agent upgrade required: this agent does not report which Solace access belongs to a subscription'],
      [{ agentDowngraded: true }, 'Agent downgraded: upgrade the agent'],
      [{ tokenRefused: true }, 'Token refused: Solace does not accept the token of the agent. Give the agent a valid token'],
      [{ statusSyncFailure: 'Status sync not started: reconnect the agent' }, 'Status sync not started: reconnect the agent'],
      [{ statusSyncError: true }, 'Status sync error: the last three status reads of a subscription failed'],
    ])('should show the problem of %j', (agentState, expected) => {
      init(withState(agentState), fakeHealth());

      expect(text('solace-agent-problems')).toBe(expected);
    });

    it('should show every problem at once', () => {
      init(withState({ agentDowngraded: true, statusSyncError: true }), fakeHealth());

      expect(fixture.nativeElement.querySelectorAll('[data-testid="solace-agent-problems"] li')).toHaveLength(2);
    });

    it('should say that the status sync error could not be loaded', () => {
      init(solace({ unavailableFacts: ['STATUS_SYNC_ERROR'] }), fakeHealth());

      expect(text('solace-agent-problems')).toBe('Status sync error: could not be loaded');
    });

    it('should show the ages and the default plan types', () => {
      init(
        withState({ defaultPlanTypes: ['OAUTH2', 'MTLS'] }),
        fakeHealth({ oldestSuccessfulRead: hoursAgo(3), heldSince: hoursAgo(5), couldNotSyncSince: hoursAgo(7) }),
      );

      expect(text('solace-oldest-read')).toBe('3 hours ago');
      expect(text('solace-held-since')).toBe('For 5 hours');
      expect(text('solace-could-not-sync-since')).toBe('For 7 hours');
      expect(text('solace-default-plan-types')).toBe('OAuth2, mTLS');
    });

    it('should not say that no status was read while the integration is held', () => {
      init(withState({ held: true, holdReason: 'ORGANIZATION_MISMATCH' }), fakeHealth({ heldSince: hoursAgo(5) }));

      expect(text('solace-oldest-read')).toBe('Not read while the integration is held');
    });
  });

  it('should list the plans not found with their subscriptions', () => {
    init(
      solace(),
      fakeHealth({
        plansNotFound: [
          { apiId: 'api', planId: 'plan', planName: 'Gold', since: hoursAgo(2), subscriptionIds: ['sub-1', 'sub-2'] },
          { apiId: 'api', planId: 'plan-2', planName: 'Silver', subscriptionIds: [] },
        ],
      }),
    );

    expect(text('solace-plans-not-found')).toBe('Gold for 2 hours Subscriptions: sub-1 sub-2 Silver No open subscription');
    expect(links('solace-plans-not-found')).toEqual([
      '/env/apis/api/plans/plan',
      '/env/apis/api/subscriptions/sub-1',
      '/env/apis/api/subscriptions/sub-2',
      '/env/apis/api/plans/plan-2',
    ]);
  });

  it('should show each count with the age of its oldest subscription', () => {
    init(
      solace(),
      fakeHealth({
        error: { count: 1, oldestSince: hoursAgo(2) },
        unknown: { count: 2, oldestSince: hoursAgo(3) },
        notFound: { count: 3, oldestSince: hoursAgo(48) },
        approvalOverdue: { count: 4, oldestSince: hoursAgo(5) },
        liveAccessOnClosed: { count: 5, oldestSince: hoursAgo(6) },
        unreadAccessRequests: { count: 6, oldestSince: hoursAgo(7) },
        heldApprovals: { count: 7, oldestSince: hoursAgo(8) },
        expiredStillLive: { count: 8, oldestSince: hoursAgo(9) },
      }),
    );

    expect(text('solace-error')).toBe('1, the oldest for 2 hours');
    expect(text('solace-unknown')).toBe('2, the oldest for 3 hours');
    expect(text('solace-not-found')).toBe('3, the oldest for 2 days');
    expect(text('solace-approval-overdue')).toBe('4, the oldest for 5 hours');
    expect(text('solace-live-on-closed')).toBe('5, the oldest for 6 hours');
    expect(text('solace-unread')).toBe('6, the oldest for 7 hours');
    expect(text('solace-expired-still-live')).toBe('8, the oldest for 9 hours');
    expect(text('solace-held-approvals')).toBe('7, the oldest for 8 hours. Certificate-only access is not confirmed.');
  });

  it('should list the access left to remove with its last state', () => {
    init(
      solace(),
      fakeHealth({
        accessesLeftToRemove: [
          { subscriptionId: 'sub-1', kind: 'ACCESS_REQUEST', state: 'PENDING' },
          { subscriptionId: 'sub-2', kind: 'REGISTRATION', state: 'LISTED', lastOutcome: 'FAILED', listedAt: hoursAgo(2) },
          { subscriptionId: 'sub-3', kind: 'ACCESS_REQUEST', state: 'LISTED', listedAt: hoursAgo(1) },
        ],
      }),
    );

    expect(text('solace-left-to-remove')).toBe(
      'Access request of subscription sub-1: removal not asked yet ' +
        'App registration of subscription sub-2: removal asked 2 hours ago, failed ' +
        'Access request of subscription sub-3: removal asked an hour ago, no answer yet',
    );
  });

  it('should list the access requests only a person can remove, after the ones Gravitee asks the agent to remove', () => {
    init(
      solace(),
      fakeHealth({
        accessesLeftToRemove: [{ subscriptionId: 'sub-1', kind: 'ACCESS_REQUEST', state: 'PENDING' }],
        accessesToRemoveByHand: [
          { subscriptionId: 'sub-2', accessRequestId: 'request-2', lastKnownStatus: 'GRANTED', lastReadAt: hoursAgo(2) },
          { subscriptionId: 'sub-3', accessRequestId: 'request-3' },
          { subscriptionId: 'sub-4', accessRequestId: 'request-4', lastKnownStatus: 'NOT_FOUND', lastReadAt: hoursAgo(3) },
        ],
      }),
    );

    expect(text('solace-left-to-remove')).toBe(
      'Access request of subscription sub-1: removal not asked yet ' +
        'Access request request-2 of closed subscription sub-2: Granted, read 2 hours ago. Remove it in Event Portal. ' +
        'Access request request-3 of closed subscription sub-3: Not read yet. Remove it in Event Portal. ' +
        'Access request request-4 of closed subscription sub-4: Not found in Solace, read 3 hours ago. Remove it in Event Portal.',
    );
  });

  describe('dismissal of a watched access', () => {
    const WATCHED: IntegrationHealth['accessesToRemoveByHand'] = [
      { subscriptionId: 'sub-1', accessRequestId: 'request-1', identityConfirmed: false },
      { subscriptionId: 'sub-2', accessRequestId: 'request-2', identityConfirmed: true },
    ];
    const snackBar = { success: jest.fn(), error: jest.fn() };

    const open = (permissions = ['environment-integration-u'], roles = [{ scope: 'ENVIRONMENT', name: 'ADMIN' }], watched = WATCHED) => {
      TestBed.inject(GioPermissionService)._setPermissions(permissions);
      TestBed.inject(GioRoleService)._setRoles(roles);
      init(solace(), fakeHealth({ accessesToRemoveByHand: watched, reservedCns: [{ commonName: 'cn-1' }] }));
    };
    const buttons = (label = 'Dismiss') =>
      TestbedHarnessEnvironment.loader(fixture).getAllHarnesses(MatButtonHarness.with({ text: label }));
    const dialogs = () => TestbedHarnessEnvironment.documentRootLoader(fixture).getAllHarnesses(MatDialogHarness);
    const answer = async (label: string) => (await (await dialogs())[0].getHarness(MatButtonHarness.with({ text: label }))).click();
    const confirm = async () => {
      await (await buttons())[0].click();
      await answer('Dismiss');
      return http.expectOne({ method: 'POST', url: `${CONSTANTS_TESTING.env.v2BaseURL}/integrations/int/watched-accesses/sub-1/_dismiss` });
    };
    const readAgain = (accessesToRemoveByHand: IntegrationHealth['accessesToRemoveByHand']) => {
      healthRequest().flush(fakeHealth({ accessesToRemoveByHand }));
      fixture.detectChanges();
    };
    beforeEach(() => {
      jest.clearAllMocks();
      Object.assign(TestBed.inject(SnackBarService), snackBar);
    });

    it.each(['ENVIRONMENT', 'ORGANIZATION'])('should be offered to an admin (%s) where the identity is not confirmed', async scope => {
      open(undefined, [{ scope, name: 'ADMIN' }]);

      const names = (await buttons()).map(async button => (await button.host()).getAttribute('aria-label'));
      expect(await Promise.all(names)).toEqual(['Dismiss access request request-1']);
      expect(text('solace-left-to-remove')).not.toContain('None');
    });

    it.each<[string, string[], { scope: string; name: string }[]]>([
      ['who cannot update integrations', ['environment-integration-r'], [{ scope: 'ENVIRONMENT', name: 'ADMIN' }]],
      ['who is not an admin', ['environment-integration-u'], [{ scope: 'ENVIRONMENT', name: 'API_PUBLISHER' }]],
    ])('should not be offered to a user %s', async (_, permissions, roles) => {
      open(permissions, roles);

      expect(await buttons()).toHaveLength(0);
      expect(text('solace-left-to-remove')).toContain('request-1');
    });

    it('should not be offered when the API does not say if the identity is confirmed', async () => {
      open(undefined, undefined, [{ subscriptionId: 'sub-1', accessRequestId: 'request-1' }]);

      expect(await buttons()).toHaveLength(0);
    });

    it('should say what it does, then dismiss and read the state again', async () => {
      open();
      await (await buttons())[0].click();
      const content = await (await dialogs())[0].getContentText();
      expect(content).toContain('Gravitee stops watching access request request-1 of closed subscription sub-1');
      expect(content).toContain('Nothing is removed in Solace');
      await answer('Cancel');
      http.expectNone(req => req.method === 'POST');

      const req = await confirm();
      expect(await (await buttons())[0].isDisabled()).toBe(true);
      expect(await (await buttons('Release CN'))[0].isDisabled()).toBe(true);
      req.flush(null, { status: 204, statusText: 'No Content' });
      fixture.detectChanges();
      expect(snackBar.success).toHaveBeenCalledWith('Access request request-1 dismissed');
      expect(await (await buttons())[0].isDisabled()).toBe(true);

      readAgain([]);
      expect(text('solace-left-to-remove')).toBe('None');
    });

    it('should show the access request as text, not as HTML', async () => {
      open(undefined, undefined, [{ subscriptionId: '<i>sub</i>', accessRequestId: '<i>request</i>', identityConfirmed: false }]);
      await (await buttons())[0].click();

      const content = await (await dialogs())[0].getContentText();
      expect(content).toContain('<i>request</i>');
      expect(content).toContain('<i>sub</i>');
    });

    it('should open one dialog when clicked twice', async () => {
      open();
      const [button] = await buttons();
      await button.click();
      // A disabled button that keeps the focus still gets clicks
      await button.click();

      expect(await dialogs()).toHaveLength(1);
    });

    it('should be offered again after a cancel', async () => {
      open();
      await (await buttons())[0].click();
      await answer('Cancel');

      expect(await (await buttons())[0].isDisabled()).toBe(false);
    });

    it('should show why the API refuses', async () => {
      open();
      (await confirm()).flush({ message: 'Not watched' }, { status: 400, statusText: 'Bad Request' });
      fixture.detectChanges();

      expect(snackBar.error).toHaveBeenCalledWith('Not watched');
      expect(text('solace-result-unknown')).toBeUndefined();
      expect(await (await buttons())[0].isDisabled()).toBe(false);
    });

    it('should read the state again when the reply is lost, and forget it at the next dismissal', async () => {
      open();
      (await confirm()).error(new ProgressEvent('error'));
      fixture.detectChanges();
      expect(text('solace-result-unknown')).toContain('The answer to the last dismissal was lost');
      expect(fixture.nativeElement.querySelectorAll('[data-testid="solace-result-unknown"]')).toHaveLength(1);
      expect(text('solace-result-unknown')).toContain('Reading the state again');
      expect(fixture.nativeElement.querySelector('[data-testid="solace-result-unknown"] + *').dataset.testid).toBe('solace-left-to-remove');
      expect(await (await buttons())[0].isDisabled()).toBe(true);
      expect(snackBar.error).not.toHaveBeenCalled();

      readAgain(WATCHED);
      expect(text('solace-result-unknown')).toContain('The list was read after the dismissal was sent');
      expect(await (await buttons())[0].isDisabled()).toBe(false);

      await (await buttons())[0].click();
      expect(text('solace-result-unknown')).toBeUndefined();
    });
  });

  describe('certificate-only access', () => {
    it('should show the unconfirmed products first, with the time spent', () => {
      init(
        withState({
          certificateOnlyAccess: [
            { productId: 'fine', confirmed: true },
            {
              productId: 'open',
              confirmed: false,
              notCheckedOnAllBrokers: 'Not checked on all brokers',
              brokers: [
                {
                  messagingServiceId: 'ms-1',
                  issue: 'BASIC_AUTH_ENABLED',
                  message: 'Basic authentication enabled on ms-1',
                  since: hoursAgo(4),
                },
                { messagingServiceId: 'ms-2', issue: 'NOT_READ', message: 'ms-2 not read' },
              ],
            },
          ],
        }),
        fakeHealth(),
      );

      expect(text('solace-certificate-only')).toBe(
        'Product open: not confirmed Not checked on all brokers Basic authentication enabled on ms-1, for 4 hours ms-2 not read ' +
          'Product fine: confirmed',
      );
    });

    it('should show where and when each broker value was read', () => {
      const readAt = '2026-12-20T10:00:00Z';
      init(
        withState({
          certificateOnlyAccess: [
            {
              productId: 'p',
              confirmed: true,
              brokerReads: [
                { messagingServiceId: 'ms-1', msgVpnName: 'vpn-1', basicAuthentication: 'DISABLED', source: 'BROKER', readAt },
                {
                  messagingServiceId: 'ms-2',
                  msgVpnName: 'vpn-2',
                  basicAuthentication: 'ENABLED',
                  source: 'MISSION_CONTROL',
                  message: 'Mission Control value, can be several hours behind the broker',
                  readAt,
                },
                { messagingServiceId: 'ms-3', basicAuthentication: 'DISABLED' },
                { messagingServiceId: 'ms-4', msgVpnName: 'vpn-4' },
              ],
            },
          ],
        }),
        fakeHealth(),
      );

      const rows = [...fixture.nativeElement.querySelectorAll('[data-testid="solace-broker-read"]')].map(row =>
        row.textContent.replace(/\s+/g, ' ').trim(),
      );
      expect(rows[0]).toMatch(/^vpn-1: basic authentication disabled, read from the broker on Dec 20, 2026, .+$/);
      expect(rows[1]).toMatch(
        /^vpn-2: basic authentication enabled, read from Mission Control on Dec 20, 2026, .+\. Mission Control value, can be several hours behind the broker$/,
      );
      expect(rows[2]).toBe(
        'Message VPN of ms-3 (could not be loaded): basic authentication disabled, source and time not reported by the agent',
      );
      expect(rows[3]).toBe('vpn-4: basic authentication could not be read');
    });
  });

  describe('self-hosted brokers', () => {
    const URL = `${CONSTANTS_TESTING.env.v2BaseURL}/integrations/int/self-hosted-brokers`;
    const UNRESOLVED = { messagingServiceId: 'ms-1', issue: 'NOT_RESOLVED' as const, message: 'Broker of ms-1 not resolved' };
    const HELD = {
      messagingServiceId: 'ms-2',
      declaredBy: 'user-1',
      declaredByName: 'Jane Doe',
      declaredAt: '2026-12-20T10:00:00Z',
      acceptance: 'We accept <i>it</i>.',
    };
    const snackBar = { success: jest.fn(), error: jest.fn() };
    let changes: number;

    const open = (
      agentState: IntegrationAgentState,
      permissions = ['environment-integration-u'],
      roles = [{ scope: 'ENVIRONMENT', name: 'ADMIN' }],
    ) => {
      TestBed.inject(GioPermissionService)._setPermissions(permissions);
      TestBed.inject(GioRoleService)._setRoles(roles);
      init(withState(agentState), fakeHealth());
      changes = 0;
      fixture.componentInstance.changed.subscribe(() => changes++);
    };
    const unresolved = (): IntegrationAgentState => ({ certificateOnlyAccess: [{ productId: 'p', brokers: [UNRESOLVED] }] });
    const buttons = (text: string) => TestbedHarnessEnvironment.loader(fixture).getAllHarnesses(MatButtonHarness.with({ text }));
    const dialog = () => TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(MatDialogHarness);
    const inDialog = async (text: string) => (await dialog()).getHarness(MatButtonHarness.with({ text }));
    const accept = async (acceptance: string) => {
      await (await buttons('Declare self-hosted'))[0].click();
      await (await (await dialog()).getHarness(MatInputHarness)).setValue(acceptance);
    };
    const declare = async () => {
      await accept(' We accept. ');
      await (await inDialog('Declare self-hosted')).click();
      return http.expectOne({ method: 'PUT', url: `${URL}/ms-1` });
    };
    const withdraw = async () => {
      await (await buttons('Withdraw'))[0].click();
      expect(await (await dialog()).getContentText()).toContain('ms-2');
      await (await inDialog('Withdraw')).click();
      return http.expectOne({ method: 'DELETE', url: `${URL}/ms-2` });
    };

    beforeEach(() => {
      jest.clearAllMocks();
      Object.assign(TestBed.inject(SnackBarService), snackBar);
    });

    it('should offer the declaration only next to a broker that could not be resolved', async () => {
      open({
        certificateOnlyAccess: [
          {
            productId: 'p',
            brokers: [
              UNRESOLVED,
              { messagingServiceId: 'ms-3', issue: 'NOT_READ', message: 'ms-3 not read' },
              { issue: 'NOT_RESOLVED', message: 'No broker' },
            ],
          },
        ],
      });

      const offered = await buttons('Declare self-hosted');
      expect(offered).toHaveLength(1);
      expect(await (await offered[0].host()).getAttribute('aria-label')).toBe('Declare self-hosted ms-1');
    });

    it.each<[string, string[], { scope: string; name: string }[]]>([
      ['who cannot update integrations', ['environment-integration-r'], [{ scope: 'ENVIRONMENT', name: 'ADMIN' }]],
      ['who is not an admin', ['environment-integration-u'], [{ scope: 'ENVIRONMENT', name: 'API_PUBLISHER' }]],
    ])('should offer nothing to a user %s', async (_, permissions, roles) => {
      open({ ...unresolved(), selfHostedDeclarations: [HELD] }, permissions, roles);

      expect(await buttons('Declare self-hosted')).toHaveLength(0);
      expect(await buttons('Withdraw')).toHaveLength(0);
      expect(text('solace-self-hosted')).toContain('ms-2, declared by Jane Doe');
    });

    it('should not submit without a written acceptance', async () => {
      open(unresolved());
      await accept('  ');

      expect(await (await dialog()).getContentText()).toContain('must have basic authentication disabled on its Message VPN');
      expect(await (await inDialog('Declare self-hosted')).isDisabled()).toBe(true);
      await (await (await dialog()).getHarness(MatInputHarness)).setValue('a'.repeat(2001));
      expect(await (await inDialog('Declare self-hosted')).isDisabled()).toBe(true);
      await (await (await dialog()).getHarness(MatInputHarness)).setValue('a'.repeat(2000));
      expect(await (await inDialog('Declare self-hosted')).isDisabled()).toBe(false);
    });

    it('should send nothing when the declaration is cancelled', async () => {
      open(unresolved());
      await accept('We accept.');
      await (await inDialog('Cancel')).click();

      http.expectNone({ method: 'PUT' });
      expect(changes).toBe(0);
    });

    it('should declare the broker with the acceptance as typed', async () => {
      open(unresolved());
      const req = await declare();
      expect(req.request.body).toEqual({ acceptance: ' We accept. ' });
      expect(changes).toBe(0);
      expect(await (await buttons('Declare self-hosted'))[0].isDisabled()).toBe(true);

      req.flush(HELD);
      expect(snackBar.success).toHaveBeenCalledWith('Broker ms-1 declared self-hosted');
      expect(changes).toBe(1);
    });

    it('should list the declarations with their author, date and acceptance', () => {
      open({
        selfHostedDeclarations: [HELD, { messagingServiceId: 'ms-4', declaredBy: 'user-2', droppedAt: '2026-12-21T10:00:00Z' }],
        selfHostedProductCount: 3,
        selfHostedDroppedCount: 1,
      });

      expect(text('solace-self-hosted-products')).toBe('3');
      expect(text('solace-self-hosted-dropped')).toBe('1');
      expect(text('solace-self-hosted')).toMatch(
        /ms-2, declared by Jane Doe on Dec 20, 2026, .+ We accept &lt;i&gt;it&lt;\/i&gt;\. .*ms-4, declared by user-2. Dropped on Dec 21, 2026, .+: the broker resolves in Solace Cloud/,
      );
    });

    it('should show no declaration part when there is none', () => {
      open({ selfHostedDeclarations: [] });

      expect(text('solace-self-hosted')).toBeUndefined();
    });

    it('should only withdraw a declaration that still holds', async () => {
      open({ selfHostedDeclarations: [HELD, { messagingServiceId: 'ms-4', droppedAt: '2026-12-21T10:00:00Z' }] });
      expect(await buttons('Withdraw')).toHaveLength(1);

      const req = await withdraw();
      expect(await (await buttons('Withdraw'))[0].isDisabled()).toBe(true);
      req.flush(null);
      expect(await (await buttons('Withdraw'))[0].isDisabled()).toBe(false);
      expect(snackBar.success).toHaveBeenCalledWith('Self-hosted declaration of broker ms-2 withdrawn');
      expect(changes).toBe(1);
    });

    it('should keep the declaration when the withdrawal is cancelled', async () => {
      open({ selfHostedDeclarations: [HELD] });
      await (await buttons('Withdraw'))[0].click();
      await (await inDialog('Cancel')).click();

      http.expectNone({ method: 'DELETE' });
    });

    it.each([
      [{ message: 'ms-1 resolves in Solace Cloud' }, 400, 'ms-1 resolves in Solace Cloud'],
      [null, 500, expect.stringContaining('500')],
      [null, 504, expect.stringContaining('The result is not known')],
    ])('should say why the declaration failed and read the integration again (%j, %i)', async (body, status, message) => {
      open(unresolved());
      (await declare()).flush(body, { status, statusText: 'Error' });

      expect(snackBar.error).toHaveBeenCalledWith(message);
      expect(snackBar.success).not.toHaveBeenCalled();
      expect(changes).toBe(1);
    });
  });

  it('should list the reserved CNs with the holders the user can see', () => {
    init(
      solace(),
      fakeHealth({
        reservedCns: [{ commonName: 'cn-1', applicationId: 'app-1', applicationName: 'App 1' }, { commonName: 'cn-2' }],
        reservedElsewhere: 3,
      }),
    );

    expect(text('solace-reserved-cns')).toBe('cn-1, held by App 1 cn-2, held by an application you cannot see');
    expect(links('solace-reserved-cns')).toEqual(['/env/applications/app-1']);
    expect(text('solace-reserved-elsewhere')).toBe('3');
  });

  describe('release of a reserved CN', () => {
    const CNS = [{ commonName: 'cn-1', applicationId: 'app-1', applicationName: 'App 1' }, { commonName: 'cn-2' }];
    const PREVIEW = {
      released: false,
      commonName: 'cn-1',
      holder: { id: 'app-1', name: 'App 1' },
      latestCertificateExpiry: '2027-03-04T10:00:00Z',
      warning: 'A certificate with this CN is still valid.',
    };
    const snackBar = { success: jest.fn(), error: jest.fn() };

    const open = (
      permissions = ['environment-integration-u'],
      roles = [{ scope: 'ENVIRONMENT', name: 'ADMIN' }],
      health = fakeHealth({ reservedCns: CNS }),
    ) => {
      TestBed.inject(GioPermissionService)._setPermissions(permissions);
      TestBed.inject(GioRoleService)._setRoles(roles);
      init(solace(), health);
    };
    const buttons = () => TestbedHarnessEnvironment.loader(fixture).getAllHarnesses(MatButtonHarness.with({ text: 'Release CN' }));
    const dialogs = () => TestbedHarnessEnvironment.documentRootLoader(fixture).getAllHarnesses(MatDialogHarness);
    const disabled = async () => Promise.all((await buttons()).map(button => button.isDisabled()));
    const expectRelease = (body: object): TestRequest => {
      const req = http.expectOne({ method: 'POST', url: `${CONSTANTS_TESTING.env.v2BaseURL}/integrations/int/cn-reservations/_release` });
      expect(req.request.body).toEqual(body);
      return req;
    };
    const ask = async (preview: object = PREVIEW) => {
      await (await buttons())[0].click();
      expectRelease({ commonName: 'cn-1', acknowledged: false }).flush(preview);
      fixture.detectChanges();
      return (await dialogs())[0];
    };
    const answer = async (dialog: MatDialogHarness, text: string) => (await dialog.getHarness(MatButtonHarness.with({ text }))).click();
    const confirm = async () => {
      await answer(await ask(), 'Release CN');
      return expectRelease({ commonName: 'cn-1', acknowledged: true });
    };
    const readAgain = (reservedCns: IntegrationHealth['reservedCns']) => {
      healthRequest().flush(fakeHealth({ reservedCns }));
      fixture.detectChanges();
    };

    beforeEach(() => {
      jest.clearAllMocks();
      Object.assign(TestBed.inject(SnackBarService), snackBar);
    });

    it.each([
      ['an environment admin', 'ENVIRONMENT'],
      ['an organization admin', 'ORGANIZATION'],
    ])('should be offered on each CN to %s', async (_, scope) => {
      open(undefined, [{ scope, name: 'ADMIN' }]);

      const names = (await buttons()).map(async button => (await button.host()).getAttribute('aria-label'));
      expect(await Promise.all(names)).toEqual(['Release CN cn-1', 'Release CN cn-2']);
      expect(await disabled()).toEqual([false, false]);
    });

    it.each<[string, string[], { scope: string; name: string }[]]>([
      ['who cannot update integrations', ['environment-integration-r'], [{ scope: 'ENVIRONMENT', name: 'ADMIN' }]],
      ['who is not an admin', ['environment-integration-u'], [{ scope: 'ENVIRONMENT', name: 'API_PUBLISHER' }]],
      ['who is only an API admin', ['environment-integration-u'], [{ scope: 'API', name: 'ADMIN' }]],
    ])('should not be offered to a user %s', async (_, permissions, roles) => {
      open(permissions, roles);

      expect(await buttons()).toHaveLength(0);
      expect(text('solace-reserved-cns')).toContain('cn-1, held by App 1');
    });

    it('should show the CN, its holder and the warning before it releases', async () => {
      open();
      const dialog = await ask();

      const content = await dialog.getContentText();
      expect(content).toContain('cn-1');
      expect(content).toContain('Held by: App 1');
      expect(content).toContain('Mar 4, 2027');
      expect(content).toContain('A certificate with this CN is still valid.');
      expect(await disabled()).toEqual([true, true]);

      await answer(dialog, 'Release CN');
      const release = expectRelease({ commonName: 'cn-1', acknowledged: true });
      expect(await disabled()).toEqual([true, true]);
      release.flush({ ...PREVIEW, released: true });
      fixture.detectChanges();
      expect(snackBar.success).toHaveBeenCalledWith('CN cn-1 released');
      expect(await disabled()).toEqual([true, true]);

      readAgain([{ commonName: 'cn-2' }]);
      expect(text('solace-reserved-cns')).toContain('cn-2');
      expect(text('solace-reserved-cns')).not.toContain('cn-1');
      expect(text('solace-result-unknown')).toBeUndefined();
      expect(await disabled()).toEqual([false]);
    });

    it.each([
      [{ id: 'app-1' }, 'Held by: app-1'],
      [undefined, 'Held by: could not be loaded'],
    ])('should confirm with what is known of the holder %j', async (holder, expected) => {
      open();
      const content = await (await ask({ ...PREVIEW, holder, latestCertificateExpiry: undefined })).getContentText();

      expect(content).toContain(expected);
      expect(content).toContain('Latest certificate expiry: not known');
    });

    it('should show names and the warning as text, not as HTML', async () => {
      open();
      const dialog = await ask({ ...PREVIEW, commonName: '<i>cn</i>', holder: { name: '<i>App</i>' }, warning: '<i>Warning</i>' });

      const content = await dialog.getContentText();
      expect(content).toContain('<i>cn</i>');
      expect(content).toContain('<i>App</i>');
      expect(content).toContain('<i>Warning</i>');
    });

    it('should keep the keyboard focus on the button while the CN is checked', async () => {
      open();
      const [button] = await buttons();
      await button.focus();
      await button.click();

      expect(await button.isDisabled()).toBe(true);
      expect(await (await button.host()).getAttribute('disabled')).toBeNull();
      expectRelease({ commonName: 'cn-1', acknowledged: false }).flush({ message: 'no' }, { status: 400, statusText: 'Bad Request' });
    });

    it('should show an error with no message as it is, not as a lost reply', async () => {
      open();
      (await confirm()).flush(null, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();

      expect(snackBar.error).toHaveBeenCalledWith(expect.stringContaining('500 Server Error'));
      expect(text('solace-result-unknown')).toBeUndefined();
    });

    it('should change nothing when the user cancels', async () => {
      open();
      await answer(await ask(), 'Cancel');

      expect(await disabled()).toEqual([false, false]);
      expect(text('solace-reserved-cns')).toContain('cn-1');
    });

    it('should send one request when clicked twice', async () => {
      open();
      const [button] = await buttons();
      await button.click();
      // A disabled button that keeps the focus still gets clicks
      await button.click();

      expectRelease({ commonName: 'cn-1', acknowledged: false }).flush({ message: 'no' }, { status: 400, statusText: 'Bad Request' });
    });

    it('should show why the API refuses before the confirmation', async () => {
      open();
      await (await buttons())[0].click();
      expectRelease({ commonName: 'cn-1', acknowledged: false }).flush(
        { message: 'Close the subscription first' },
        { status: 400, statusText: 'Bad Request' },
      );
      fixture.detectChanges();

      expect(snackBar.error).toHaveBeenCalledWith('Close the subscription first');
      expect(await dialogs()).toHaveLength(0);
      expect(text('solace-reserved-cns')).toContain('cn-1');
      expect(await disabled()).toEqual([false, false]);
    });

    it('should say that nothing changed when the reply before the confirmation is lost', async () => {
      open();
      await (await buttons())[0].click();
      expectRelease({ commonName: 'cn-1', acknowledged: false }).error(new ProgressEvent('error'));
      fixture.detectChanges();

      expect(snackBar.error).toHaveBeenCalledWith('The CN could not be checked. Nothing was released.');
      expect(text('solace-result-unknown')).toBeUndefined();
      expect(await disabled()).toEqual([false, false]);
    });

    it('should show why the API refuses after the confirmation', async () => {
      open();
      (await confirm()).flush({ message: 'The reservation changed' }, { status: 503, statusText: 'Unavailable' });
      fixture.detectChanges();

      expect(snackBar.error).toHaveBeenCalledWith('The reservation changed');
      expect(text('solace-result-unknown')).toBeUndefined();
      expect(text('solace-reserved-cns')).toContain('cn-1');
      expect(await disabled()).toEqual([false, false]);
    });

    it('should read the state again when the reply to the release is lost, and forget it at the next release', async () => {
      open();
      (await confirm()).error(new ProgressEvent('error'));
      fixture.detectChanges();
      expect(text('solace-result-unknown')).toContain('The result is not known');
      expect(text('solace-result-unknown')).toContain('Reading the state again');
      expect(text('solace-result-unknown')).toContain('The answer to the last release was lost');
      expect(fixture.nativeElement.querySelector('[data-testid="solace-result-unknown"] + *').dataset.testid).toBe('solace-reserved-cns');
      expect(await disabled()).toEqual([true, true]);
      expect(snackBar.error).not.toHaveBeenCalled();

      readAgain(CNS);
      expect(text('solace-result-unknown')).toContain('The list was read after the release was sent');
      expect(await disabled()).toEqual([false, false]);

      await answer(await ask(), 'Cancel');
      expect(text('solace-result-unknown')).toBeUndefined();
    });

    it('should not offer the release again when the state cannot be read after a lost reply', async () => {
      open();
      (await confirm()).error(new ProgressEvent('error'));
      healthRequest().flush({ message: 'boom' }, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();

      expect(text('solace-result-unknown')).toContain('The state could not be read again. Reload the page.');
      expect(text('solace-reserved-cns')).toContain('Could not be loaded');
      expect(await buttons()).toHaveLength(0);
    });
  });

  describe('reserved prefix client ids', () => {
    it('should list the ones the user can see and the count of all', () => {
      init(
        solace({
          reservedPrefixClientIds: [{ applicationId: 'app-1', applicationName: 'App 1', clientId: 'prefix-1' }],
          reservedPrefixClientIdCount: 2,
        }),
        fakeHealth(),
      );

      expect(text('solace-reserved-prefix')).toBe(
        '2 in this environment. Only those of applications you can see are listed. prefix-1, used by App 1',
      );
      expect(links('solace-reserved-prefix')).toEqual(['/env/applications/app-1']);
    });

    it('should not say that some are left out when all are listed', () => {
      init(
        solace({ reservedPrefixClientIds: [{ applicationId: 'app-1', clientId: 'prefix-1' }], reservedPrefixClientIdCount: 1 }),
        fakeHealth(),
      );

      expect(text('solace-reserved-prefix')).toBe('1 in this environment. prefix-1, used by app-1');
    });

    it('should still give the count to a user who can list none', () => {
      init(solace({ reservedPrefixClientIdCount: 2 }), fakeHealth());

      expect(text('solace-reserved-prefix')).toBe('2 in this environment. Only those of applications you can see are listed.');
    });

    it('should say that they could not be loaded', () => {
      init(solace({ unavailableFacts: ['RESERVED_PREFIX_CLIENT_IDS'] }), fakeHealth());

      expect(text('solace-reserved-prefix')).toBe('Could not be loaded');
      expect(text('solace-agent-problems')).toBe('None');
    });
  });

  describe('failed reads', () => {
    const healthParts = [
      'solace-held-since',
      'solace-could-not-sync-since',
      'solace-oldest-read',
      'solace-plans-not-found',
      'solace-subscriptions',
      'solace-held-approvals',
      'solace-left-to-remove',
      'solace-reserved-cns',
      'solace-reserved-elsewhere',
    ];
    const integrationParts = [
      'solace-mtls',
      'solace-agent-problems',
      'solace-default-plan-types',
      'solace-certificate-only',
      'solace-reserved-prefix',
    ];

    it('should only lose the parts of the health', () => {
      initWithFailedHealth(withState({ mtlsSupported: true, defaultPlanTypes: ['MTLS'] }));

      healthParts.forEach(part => expect([part, text(part)]).toEqual([part, 'Could not be loaded']));
      integrationParts.forEach(part => expect([part, text(part)]).not.toEqual([part, 'Could not be loaded']));
    });

    it('should only lose the parts of the integration', () => {
      init(undefined, fakeHealth());

      integrationParts.forEach(part => expect([part, text(part)]).toEqual([part, 'Could not be loaded']));
      healthParts.forEach(part => expect([part, text(part)]).not.toEqual([part, 'Could not be loaded']));
    });

    it.each<[IntegrationHealth['unavailableFacts'][number], string[]]>([
      ['PLANS_NOT_FOUND', ['solace-plans-not-found']],
      ['ACCESSES_LEFT_TO_REMOVE', ['solace-left-to-remove']],
      ['RESERVED_CNS', ['solace-reserved-cns', 'solace-reserved-elsewhere']],
      ['UNREAD_ACCESS_REQUESTS', ['solace-unread']],
    ])('should only lose %s', (fact, parts) => {
      init(
        solace(),
        fakeHealth({
          plansNotFound: undefined,
          accessesLeftToRemove: undefined,
          reservedCns: undefined,
          reservedElsewhere: undefined,
          unreadAccessRequests: undefined,
          unavailableFacts: [fact],
        }),
      );

      const all = ['solace-plans-not-found', 'solace-left-to-remove', 'solace-reserved-cns', 'solace-reserved-elsewhere', 'solace-unread'];
      expect(all.filter(part => text(part) === 'Could not be loaded')).toEqual(parts);
    });

    it('should show nothing when the provider is unknown and there is no health', () => {
      init(undefined, null);

      expect(fixture.nativeElement.textContent.trim()).toBe('');
    });

    it('should show nothing while the provider is unknown', () => {
      create(undefined);

      expect(fixture.nativeElement.textContent.trim()).toBe('');
      healthRequest().flush(null);
    });
  });

  it('should read the health again only when an ingestion ends', () => {
    const pendingJob = { id: 'job', status: AsyncJobStatus.PENDING, startedAt: hoursAgo(1) };
    init(solace({ pendingJob }), fakeHealth({ federatedMtlsSubscriptions: 1 }));

    fixture.componentRef.setInput('integration', solace({ pendingJob }));
    fixture.detectChanges();
    http.expectNone(`${CONSTANTS_TESTING.env.v2BaseURL}/integrations/int/health`);

    fixture.componentRef.setInput('integration', solace());
    fixture.detectChanges();
    healthRequest().flush(fakeHealth({ federatedMtlsSubscriptions: 2 }));
    fixture.detectChanges();

    expect(text('solace-mtls-subscriptions')).toBe('2');

    // Another ingestion starts while the page is open
    fixture.componentRef.setInput('integration', solace({ pendingJob }));
    fixture.detectChanges();
    http.expectNone(`${CONSTANTS_TESTING.env.v2BaseURL}/integrations/int/health`);
  });
});
