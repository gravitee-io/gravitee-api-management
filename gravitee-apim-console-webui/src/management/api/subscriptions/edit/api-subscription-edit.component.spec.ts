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
import { HarnessLoader } from '@angular/cdk/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { MatIconTestingModule } from '@angular/material/icon/testing';
import { InteractivityChecker } from '@angular/cdk/a11y';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatRadioGroupHarness } from '@angular/material/radio/testing';
import { MatDialogHarness } from '@angular/material/dialog/testing';
import { MatButtonHarness } from '@angular/material/button/testing';
import { MatInputHarness } from '@angular/material/input/testing';
import { set } from 'lodash';
import { GioConfirmDialogHarness } from '@gravitee/ui-particles-angular';
import { ActivatedRoute } from '@angular/router';

import { ApiSubscriptionEditComponent } from './api-subscription-edit.component';
import { ApiSubscriptionEditHarness } from './api-subscription-edit.harness';

import { SubscriptionEditPushConfigHarness } from '../../../../components/subscription-edit-push-config/subscription-edit-push-config.harness';
import { SubscriptionEditPushConfigDialogHarness } from '../../../../components/subscription-edit-push-config-dialog/subscription-edit-push-config-dialog.harness';
import { CONSTANTS_TESTING, GioTestingModule } from '../../../../shared/testing';
import { ApiSubscriptionsModule } from '../api-subscriptions.module';
import {
  AcceptSubscription,
  BaseApplication,
  fakeApiFederated,
  fakeApiV4,
  fakeBasePlan,
  fakePlanV4,
  fakeSubscription,
  GenericApi,
  Plan,
  PlanMode,
  Subscription,
  SubscriptionStatus,
  UpdateSubscription,
  VerifySubscription,
} from '../../../../entities/management-api-v2';
import { ApiKeyValidationHarness } from '../components/api-key-validation/api-key-validation.harness';
import { ApiKey, fakeApiKey } from '../../../../entities/management-api-v2/api-key';
import { GioTestingPermissionProvider } from '../../../../shared/components/gio-permission/gio-permission.service';
import { ApiPortalSubscriptionValidateDialogHarness } from '../components/dialogs/validate/api-portal-subscription-validate-dialog.harness';
import { Constants } from '../../../../entities/Constants';
import { SnackBarService } from '../../../../services-ngx/snack-bar.service';

const SUBSCRIPTION_ID = 'my-nice-subscription';
const API_ID = 'api_1';
const APP_ID = 'my-application';
const PLAN_ID = 'a-nice-plan-id';
const BASIC_SUBSCRIPTION = (apiKeyMode: BaseApplication['apiKeyMode'] = 'UNSPECIFIED', status: SubscriptionStatus = 'ACCEPTED') =>
  fakeSubscription({
    id: SUBSCRIPTION_ID,
    plan: fakeBasePlan({ id: PLAN_ID }),
    status: status,
    application: {
      id: APP_ID,
      name: 'My Application',
      domain: 'https://my-domain.com',
      type: 'My special type',
      primaryOwner: {
        id: 'my-primary-owner',
        displayName: 'Primary Owner',
      },
      apiKeyMode,
    },
  });

describe('ApiSubscriptionEditComponent', () => {
  let fixture: ComponentFixture<ApiSubscriptionEditComponent>;
  let loader: HarnessLoader;
  let rootLoader: HarnessLoader;
  let httpTestingController: HttpTestingController;

  const fakeSnackBarService = {
    success: jest.fn(),
    error: jest.fn(),
  };

  const PENDING_MTLS_SUBSCRIPTION = (): Subscription => ({
    ...BASIC_SUBSCRIPTION(),
    status: 'PENDING',
    plan: { id: 'mtls-plan', name: 'mTLS plan', security: { type: 'MTLS' } },
    federatedMtlsCommonName: 'client-cn',
  });

  const init = async () => {
    await TestBed.configureTestingModule({
      imports: [ApiSubscriptionsModule, NoopAnimationsModule, GioTestingModule, MatIconTestingModule],
      providers: [
        { provide: GioTestingPermissionProvider, useValue: ['api-subscription-u', 'api-subscription-r', 'api-subscription-d'] },
        { provide: Constants, useValue: CONSTANTS_TESTING },
        { provide: SnackBarService, useValue: fakeSnackBarService },
        {
          provide: InteractivityChecker,
          useValue: {
            isFocusable: () => true, // This traps focus checks and so avoid warnings when dealing with
            isTabbable: () => true, // Allows tabbing and avoids warnings
          },
        },
      ],
    }).compileComponents();
  };

  beforeEach(async () => {
    await init();
  });

  afterEach(() => {
    jest.clearAllMocks();
    httpTestingController.verify();
  });

  describe('details', () => {
    it('should load accepted subscription', async () => {
      await initComponent();
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);

      expect(await harness.getId()).toEqual(SUBSCRIPTION_ID);
      expect(await harness.getPlan()).toEqual('Default plan (API_KEY)');
      expect(await harness.getStatus()).toEqual('ACCEPTED');
      expect(await harness.getApplication()).toEqual('My Application (Primary Owner) - Type: My special type');
      expect(await harness.getSubscribedBy()).toEqual('My subscriber');
      expect(await harness.getSubscriberMessage()).toEqual('My consumer message');
      expect(await harness.getPublisherMessage()).toEqual('My publisher message');
      expect(await harness.getCreatedAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getProcessedAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getClosedAt()).toEqual('-');
      expect(await harness.getPausedAt()).toEqual('-');
      expect(await harness.getStartingAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getEndingAt()).toEqual('-');
      expect(await harness.getDomain()).toEqual('https://my-domain.com');
      expect(await harness.metadataEditorIsVisible()).toEqual(true);

      expect(await harness.footerIsVisible()).toEqual(true);

      expect(await harness.transferBtnIsVisible()).toEqual(true);
      expect(await harness.pauseBtnIsVisible()).toEqual(true);
      expect(await harness.resumeBtnIsVisible()).toEqual(false);
      expect(await harness.changeEndDateBtnIsVisible()).toEqual(true);
      expect(await harness.closeBtnIsVisible()).toEqual(true);

      expect(await harness.validateBtnIsVisible()).toEqual(false);
      expect(await harness.rejectBtnIsVisible()).toEqual(false);
    });

    it('should load accepted subscription with consumer status', async () => {
      await initComponent({
        subscription: {
          ...BASIC_SUBSCRIPTION(),
          consumerStatus: 'FAILURE',
          failureCause: 'Error occurred during message processing',

          plan: { ...BASIC_SUBSCRIPTION().plan, mode: 'PUSH', security: null },
        },
      });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.getFailureCause()).toEqual('Error occurred during message processing');
      expect(await harness.getCreatedAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getUpdatedAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getConsumerStatus()).toEqual('FAILURE');
    });

    it('should show the Solace access of a subscription of a Solace API', async () => {
      await initComponent({
        subscription: { ...BASIC_SUBSCRIPTION(), providerAccess: { status: 'GRANTED' } },
        api: fakeApiFederated({
          id: API_ID,
          originContext: { origin: 'INTEGRATION', integrationId: 'integration', integrationName: 'Solace', provider: 'solace' },
        }),
      });
      expectApiKeyListGet();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('[data-testid="federated-access-status"]')?.textContent.trim()).toEqual('Granted');
    });

    it('should show the Solace access of a subscription of the Kubernetes operator, without any action', async () => {
      await initComponent({
        subscription: { ...BASIC_SUBSCRIPTION(), origin: 'KUBERNETES', providerAccess: { status: 'GRANTED' } },
        api: fakeApiFederated({
          id: API_ID,
          originContext: { origin: 'INTEGRATION', integrationId: 'integration', integrationName: 'Solace', provider: 'solace' },
        }),
      });
      expectApiKeyListGet();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('[data-testid="federated-access-status"]')?.textContent.trim()).toEqual('Granted');
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.footerIsVisible()).toEqual(false);
    });

    it('should not show the approval check of a pending mTLS subscription on a federated API of another provider', async () => {
      await initComponent({ subscription: PENDING_MTLS_SUBSCRIPTION(), api: fakeApiFederated({ id: API_ID }) });
      expectApiKeyListGet();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('federated-approval-check')).toBeNull();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openValidateDialog();
      const validateDialog = await rootLoader.getHarness(ApiPortalSubscriptionValidateDialogHarness);
      expect(await validateDialog.getText()).not.toContain('Before you approve');
    });

    it('should not add the approval check to the dialog of a pending OAuth2 subscription of a Solace API', async () => {
      await initComponent({
        subscription: { ...PENDING_MTLS_SUBSCRIPTION(), plan: { id: 'plan', name: 'Plan', security: { type: 'OAUTH2' } } },
        api: fakeApiFederated({
          id: API_ID,
          originContext: { origin: 'INTEGRATION', integrationId: 'integration', integrationName: 'Solace', provider: 'solace' },
        }),
      });
      expectApiKeyListGet();
      fixture.detectChanges();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openValidateDialog();
      await rootLoader.getHarness(ApiPortalSubscriptionValidateDialogHarness);
      expect(document.querySelector('#validateSubscriptionDialog federated-approval-check')).toBeNull();
    });

    it.each<[string, Partial<Subscription>, string]>([
      ['known', { approvalBrokers: [{ messagingServiceId: 'service-1', msgVpnName: 'vpn-1' }] }, 'vpn-1'],
      ['not loaded', { unavailableFacts: ['APPROVAL_BROKERS'] }, 'Could not be loaded'],
    ])('should show what to check on the page and in the dialog, then approve, with Message VPNs %s', async (_, facts, expected) => {
      await initComponent({
        subscription: { ...PENDING_MTLS_SUBSCRIPTION(), ...facts },
        api: fakeApiFederated({
          id: API_ID,
          originContext: { origin: 'INTEGRATION', integrationId: 'integration', integrationName: 'Solace', provider: 'solace' },
        }),
      });
      expectApiKeyListGet();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('[data-testid="approval-check-brokers"]')?.textContent).toContain(expected);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openValidateDialog();
      const validateDialog = await rootLoader.getHarness(ApiPortalSubscriptionValidateDialogHarness);
      const dialogText = await validateDialog.getText();
      expect(dialogText).toContain('Before you approve');
      expect(dialogText).toContain('client-cn');
      expect(dialogText).toContain(expected);
      // The check can be longer than the dialog: the keyboard reaches it, to scroll it.
      expect(document.querySelector<HTMLElement>('#validateSubscriptionDialog federated-approval-check').tabIndex).toEqual(0);

      await validateDialog.validateSubscription();
      expectApiSubscriptionValidate(SUBSCRIPTION_ID, {}, BASIC_SUBSCRIPTION());
      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet();
      expectApiGet();
    });

    it('should not show the Solace access on a federated API of another provider', async () => {
      await initComponent({ api: fakeApiFederated({ id: API_ID }) });
      expectApiKeyListGet();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('federated-access')).toBeNull();
    });

    it('should load federated subscription', async () => {
      await initComponent({ api: fakeApiFederated({ id: API_ID }) });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);

      expect(await harness.getId()).toEqual(SUBSCRIPTION_ID);
      expect(await harness.getPlan()).toEqual('Default plan (API_KEY)');
      expect(await harness.getStatus()).toEqual('ACCEPTED');
      expect(await harness.getApplication()).toEqual('My Application (Primary Owner) - Type: My special type');
      expect(await harness.getSubscribedBy()).toEqual('My subscriber');
      expect(await harness.getSubscriberMessage()).toEqual('My consumer message');
      expect(await harness.getPublisherMessage()).toEqual('My publisher message');
      expect(await harness.getCreatedAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getProcessedAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getClosedAt()).toEqual('-');
      expect(await harness.getPausedAt()).toEqual('-');
      expect(await harness.getStartingAt()).toEqual('Jan 1, 2020, 12:00:00 AM');
      expect(await harness.getEndingAt()).toEqual('-');
      expect(await harness.getDomain()).toEqual('https://my-domain.com');

      expect(await harness.footerIsVisible()).toEqual(true);

      expect(await harness.transferBtnIsVisible()).toEqual(false);
      expect(await harness.pauseBtnIsVisible()).toEqual(false);
      expect(await harness.resumeBtnIsVisible()).toEqual(false);
      expect(await harness.changeEndDateBtnIsVisible()).toEqual(false);
      expect(await harness.closeBtnIsVisible()).toEqual(true);

      expect(await harness.validateBtnIsVisible()).toEqual(false);
      expect(await harness.rejectBtnIsVisible()).toEqual(false);
    });

    it('should load pending subscription', async () => {
      const pendingSubscription = BASIC_SUBSCRIPTION();
      pendingSubscription.status = 'PENDING';
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);

      expect(await harness.getStatus()).toEqual('PENDING');

      expect(await harness.footerIsVisible()).toEqual(true);

      expect(await harness.transferBtnIsVisible()).toEqual(false);
      expect(await harness.pauseBtnIsVisible()).toEqual(false);
      expect(await harness.changeEndDateBtnIsVisible()).toEqual(false);
      expect(await harness.closeBtnIsVisible()).toEqual(false);

      expect(await harness.validateBtnIsVisible()).toEqual(true);
      expect(await harness.rejectBtnIsVisible()).toEqual(true);
    });

    it('should load rejected subscription', async () => {
      const rejectedSubscription = BASIC_SUBSCRIPTION();
      rejectedSubscription.status = 'REJECTED';
      await initComponent({ subscription: rejectedSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);

      expect(await harness.getStatus()).toEqual('REJECTED');

      expect(await harness.footerIsVisible()).toEqual(false);

      expect(await harness.transferBtnIsVisible()).toEqual(false);
      expect(await harness.pauseBtnIsVisible()).toEqual(false);
      expect(await harness.changeEndDateBtnIsVisible()).toEqual(false);
      expect(await harness.closeBtnIsVisible()).toEqual(false);

      expect(await harness.validateBtnIsVisible()).toEqual(false);
      expect(await harness.rejectBtnIsVisible()).toEqual(false);
    });

    it('should display closed subscription', async () => {
      const closedSubscription = BASIC_SUBSCRIPTION();
      closedSubscription.status = 'CLOSED';
      await initComponent({ subscription: closedSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);

      expect(await harness.getStatus()).toEqual('CLOSED');
      expect(await harness.pauseBtnIsVisible()).toEqual(false);
      expect(await harness.resumeBtnIsVisible()).toEqual(false);
    });

    it('should not load footer in read-only mode', async () => {
      await initComponent({ subscription: BASIC_SUBSCRIPTION('SHARED'), permissions: ['api-subscription-r'] });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.footerIsVisible()).toEqual(false);
    });
  });

  describe('metadata display', () => {
    it('should show dash when subscription has no metadata', async () => {
      await initComponent({ subscription: { ...BASIC_SUBSCRIPTION(), metadata: undefined } });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.getMetadata()).toEqual('-');
      expect(await harness.metadataEditorIsVisible()).toEqual(false);
    });

    it('should show monaco editor when subscription has metadata', async () => {
      await initComponent({ subscription: BASIC_SUBSCRIPTION() });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.metadataEditorIsVisible()).toEqual(true);
    });
  });

  describe('transfer subscription', () => {
    it('should transfer subscription to new push plan', async () => {
      const pushPlanSubscription = BASIC_SUBSCRIPTION();
      pushPlanSubscription.plan = fakeBasePlan({ id: PLAN_ID, security: { type: undefined, configuration: {} } });
      await initComponent({ subscription: pushPlanSubscription });

      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.transferBtnIsVisible()).toEqual(true);

      await harness.openTransferDialog();

      const transferDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#transferSubscriptionDialog' }),
      );
      expectApiPlansList(
        [
          fakePlanV4({ id: PLAN_ID, name: 'original', mode: 'PUSH', security: { type: undefined, configuration: {} } }),
          fakePlanV4({ id: 'new-id', name: 'new', generalConditions: '', mode: 'PUSH', security: { type: undefined, configuration: {} } }),
          fakePlanV4({ id: 'other-id', name: 'other', mode: 'PUSH', security: { type: undefined, configuration: {} } }),
        ],
        [],
        'PUSH',
      );
      expect(await transferDialog.getTitleText()).toEqual('Transfer your subscription');

      const radioGroup = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(MatRadioGroupHarness);
      expect(await radioGroup.getRadioButtons().then(buttons => buttons.length)).toEqual(2);
      expect(await radioGroup.getRadioButtons({ label: 'other' }).then(btn => btn[0].isDisabled())).toEqual(true);
      expect(await radioGroup.getRadioButtons({ label: 'new' }).then(btn => btn[0].isDisabled())).toEqual(false);
      const transferBtn = await transferDialog.getHarness(MatButtonHarness.with({ text: 'Transfer' }));
      expect(await transferBtn.isDisabled()).toEqual(true);

      await radioGroup.checkRadioButton({ label: 'new' });
      expect(await radioGroup.getCheckedValue()).toEqual('new-id');

      expect(await transferBtn.isDisabled()).toEqual(false);
      await transferBtn.click();

      expectApiSubscriptionTransfer(
        SUBSCRIPTION_ID,
        'new-id',
        fakeSubscription({ id: SUBSCRIPTION_ID, plan: fakeBasePlan({ id: 'new-id', name: 'new' }) }),
      );
      const newSubscription = BASIC_SUBSCRIPTION();
      newSubscription.plan = fakePlanV4({
        id: 'new-id',
        name: 'new',
        generalConditions: '',
        security: { type: undefined, configuration: {} },
      });
      expectApiSubscriptionGet(newSubscription);
      expectApiKeyListGet();
      expectApiGet();
    });

    it('should not transfer subscription on cancel', async () => {
      await initComponent();
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.transferBtnIsVisible()).toEqual(true);

      await harness.openTransferDialog();

      const transferDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#transferSubscriptionDialog' }),
      );
      expectApiPlansList(
        [
          fakePlanV4({ id: PLAN_ID, name: 'original' }),
          fakePlanV4({ id: 'new-id', name: 'new', generalConditions: '' }),
          fakePlanV4({ id: 'other-id', name: 'other' }),
        ],
        ['API_KEY'],
        'STANDARD',
      );

      await transferDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' })).then(btn => btn.click());

      expect(await harness.getPlan()).toEqual('Default plan (API_KEY)');
    });
  });

  describe('pause subscription', () => {
    const API_KEYS_DIALOG_TXT = 'All Api-keys associated to this subscription will be paused and unusable.';

    it('should pause subscription', async () => {
      await initComponent({ subscription: BASIC_SUBSCRIPTION('EXCLUSIVE') });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.pauseBtnIsVisible()).toEqual(true);

      await harness.openPauseDialog();

      const pauseDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmPauseSubscriptionDialog' }),
      );
      expect(await pauseDialog.getTitleText()).toEqual('Pause your subscription');
      // expect the dialog specific to sharedApiKeyMode to be present
      expect(await pauseDialog.getContentText().then(txt => txt.indexOf(API_KEYS_DIALOG_TXT) !== -1)).toEqual(true);

      const pauseBtn = await pauseDialog.getHarness(MatButtonHarness.with({ text: 'Pause' }));
      expect(await pauseBtn.isDisabled()).toEqual(false);
      await pauseBtn.click();

      const pausedSubscription = BASIC_SUBSCRIPTION();
      pausedSubscription.status = 'PAUSED';

      expectApiSubscriptionPause(SUBSCRIPTION_ID, pausedSubscription);
      expectApiSubscriptionGet(pausedSubscription);
      expectApiKeyListGet();
      expectApiGet();
    });
    it('should not pause subscription on cancel', async () => {
      await initComponent();
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openPauseDialog();

      const pauseDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmPauseSubscriptionDialog' }),
      );
      const cancelBtn = await pauseDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();

      expect(await harness.getStatus()).toEqual('ACCEPTED');
    });
    it('should not contain info about shared API Key', async () => {
      const keylessSubscription = BASIC_SUBSCRIPTION();
      keylessSubscription.plan = fakeBasePlan({ security: { type: 'KEY_LESS' } });
      await initComponent({ subscription: keylessSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openPauseDialog();

      const pauseDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmPauseSubscriptionDialog' }),
      );
      expect(await pauseDialog.getContentText().then(txt => txt.indexOf(API_KEYS_DIALOG_TXT))).toEqual(-1);
    });
  });

  describe('resume failed subscription', () => {
    const failedSubscription = BASIC_SUBSCRIPTION();
    failedSubscription.consumerStatus = 'FAILURE';

    it('should resume failed subscription', async () => {
      await initComponent({ subscription: failedSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.resumeFailureBtnIsVisible()).toEqual(true);

      await harness.openResumeFailureDialog();

      const resumeDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmResumeFailureSubscriptionDialog' }),
      );
      expect(await resumeDialog.getTitleText()).toEqual('Resume your failure subscription');

      const resumeBtn = await resumeDialog.getHarness(MatButtonHarness.with({ text: 'Resume' }));
      expect(await resumeBtn.isDisabled()).toEqual(false);
      await resumeBtn.click();

      expectApiSubscriptionFailureResume(SUBSCRIPTION_ID, BASIC_SUBSCRIPTION());
      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet();
      expectApiGet();
    });
  });

  describe('resume subscription', () => {
    const pausedSubscription = BASIC_SUBSCRIPTION();
    pausedSubscription.status = 'PAUSED';

    it('should resume subscription', async () => {
      await initComponent({ subscription: pausedSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.resumeBtnIsVisible()).toEqual(true);

      await harness.openResumeDialog();

      const resumeDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmResumeSubscriptionDialog' }),
      );
      expect(await resumeDialog.getTitleText()).toEqual('Resume your subscription');

      const resumeBtn = await resumeDialog.getHarness(MatButtonHarness.with({ text: 'Resume' }));
      expect(await resumeBtn.isDisabled()).toEqual(false);
      await resumeBtn.click();

      expectApiSubscriptionResume(SUBSCRIPTION_ID, BASIC_SUBSCRIPTION());
      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet();
      expectApiGet();
    });
    it('should not resume subscription on cancel', async () => {
      await initComponent({ subscription: pausedSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openResumeDialog();

      const resumeDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmResumeSubscriptionDialog' }),
      );
      const cancelBtn = await resumeDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();

      expect(await harness.getStatus()).toEqual('PAUSED');
    });
  });

  describe('change end date', () => {
    it('should assign end date with no current end date', async () => {
      await initComponent();
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.getEndingAt()).toEqual('-');
      expect(await harness.changeEndDateBtnIsVisible()).toEqual(true);
      await harness.openChangeEndDateDialog();

      const changeEndDateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#changeEndDateDialog' }),
      );
      expect(await changeEndDateDialog.getTitleText()).toEqual('Change the subscription end date');

      const datepicker = await changeEndDateDialog.getHarness(MatInputHarness.with({ selector: '[formControlName="endDate"]' }));
      expect(await datepicker.getValue()).toEqual('');

      const changeEndDateBtn = await changeEndDateDialog.getHarness(MatButtonHarness.with({ text: 'Change end date' }));

      expect(await changeEndDateBtn.isDisabled()).toEqual(true);
      await datepicker.setValue('01/01/2080, 12:00 AM');

      expect(await changeEndDateBtn.isDisabled()).toEqual(false);
      await changeEndDateBtn.click();

      const endingAt: Date = new Date('01/01/2080');
      const newEndDateSubscription = BASIC_SUBSCRIPTION();
      newEndDateSubscription.endingAt = endingAt;

      expectApiSubscriptionUpdate(
        SUBSCRIPTION_ID,
        {
          startingAt: BASIC_SUBSCRIPTION().startingAt,
          endingAt,
          consumerConfiguration: BASIC_SUBSCRIPTION().consumerConfiguration,
          metadata: BASIC_SUBSCRIPTION().metadata,
        },
        newEndDateSubscription,
      );

      expectApiSubscriptionGet(newEndDateSubscription);
      expectApiKeyListGet();
      expectApiGet();
      expect(await harness.getEndingAt()).toEqual('Jan 1, 2080, 12:00:00 AM');
    });

    it('should change existing end date', async () => {
      const endingAt = new Date('01/01/2080');

      const endingAtSubscription = BASIC_SUBSCRIPTION('EXCLUSIVE');
      endingAtSubscription.endingAt = endingAt;

      await initComponent({ subscription: endingAtSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.getEndingAt()).toEqual('Jan 1, 2080, 12:00:00 AM');

      await harness.openChangeEndDateDialog();

      const changeEndDateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#changeEndDateDialog' }),
      );

      const datepicker = await changeEndDateDialog.getHarness(MatInputHarness.with({ selector: '[formControlName="endDate"]' }));
      expect(await datepicker.getValue()).toEqual('1/1/2080 12:00 AM');

      const changeEndDateBtn = await changeEndDateDialog.getHarness(MatButtonHarness.with({ text: 'Change end date' }));

      expect(await changeEndDateBtn.isDisabled()).toEqual(true);
      await datepicker.setValue('01/02/2080, 12:00 AM');

      expect(await changeEndDateBtn.isDisabled()).toEqual(false);
      await changeEndDateBtn.click();

      const newEndingAt: Date = new Date('01/02/2080');
      const newEndDateSubscription = BASIC_SUBSCRIPTION();
      newEndDateSubscription.endingAt = newEndingAt;

      expectApiSubscriptionUpdate(
        SUBSCRIPTION_ID,
        {
          startingAt: BASIC_SUBSCRIPTION().startingAt,
          endingAt: newEndingAt,
          consumerConfiguration: BASIC_SUBSCRIPTION().consumerConfiguration,
          metadata: BASIC_SUBSCRIPTION().metadata,
        },
        newEndDateSubscription,
      );

      expectApiSubscriptionGet(newEndDateSubscription);
      expectApiKeyListGet();
      expectApiGet();
      expect(await harness.getEndingAt()).toEqual('Jan 2, 2080, 12:00:00 AM');
    });

    it('should not change end date on cancel', async () => {
      await initComponent();
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openChangeEndDateDialog();

      const changeEndDateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#changeEndDateDialog' }),
      );
      const cancelBtn = await changeEndDateDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();
    });
  });

  describe('close subscription', () => {
    beforeEach(async () => {
      await initComponent();
      expectApiKeyListGet();
    });
    it('should close subscription', async () => {
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.closeBtnIsVisible()).toEqual(true);
      expect(await harness.getStatus()).toEqual('ACCEPTED');

      await harness.openCloseDialog();

      const closeDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmCloseSubscriptionDialog' }),
      );
      expect(await closeDialog.getTitleText()).toEqual('Close your subscription');

      const closeBtn = await closeDialog.getHarness(MatButtonHarness.with({ text: 'Close' }));
      expect(await closeBtn.isDisabled()).toEqual(false);
      await closeBtn.click();

      expectApiSubscriptionClose(SUBSCRIPTION_ID, BASIC_SUBSCRIPTION());
      const closedSubscription = BASIC_SUBSCRIPTION();
      closedSubscription.status = 'CLOSED';
      expectApiSubscriptionGet(closedSubscription);
      expectApiKeyListGet();
      expectApiGet();
    });
    it('should show why a close is refused', async () => {
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openCloseDialog();
      const closeDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmCloseSubscriptionDialog' }),
      );
      await (await closeDialog.getHarness(MatButtonHarness.with({ text: 'Close' }))).click();

      httpTestingController
        .expectOne({ url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${SUBSCRIPTION_ID}/_close`, method: 'POST' })
        .flush({ message: 'Solace has not confirmed the removal' }, { status: 400, statusText: 'Bad Request' });

      expect(fakeSnackBarService.error).toHaveBeenCalledWith('Solace has not confirmed the removal');
      expect(await harness.getStatus()).toEqual('ACCEPTED');
    });
    it('should not close subscription on cancel', async () => {
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.closeBtnIsVisible()).toEqual(true);

      await harness.openCloseDialog();

      const closeDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#confirmCloseSubscriptionDialog' }),
      );
      const cancelBtn = await closeDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();

      expect(await harness.getStatus()).toEqual('ACCEPTED');
    });
  });

  describe('Solace actions', () => {
    const SOLACE_API = fakeApiFederated({
      id: API_ID,
      originContext: { origin: 'INTEGRATION', integrationId: 'integration', integrationName: 'Solace', provider: 'solace' },
    });
    const NOT_FOUND_MTLS = (): Subscription => ({
      ...BASIC_SUBSCRIPTION(),
      plan: { id: 'mtls-plan', name: 'mTLS plan', security: { type: 'MTLS' } },
      providerAccess: { status: 'NOT_FOUND' },
      metadata: { identityConfirmed: 'true', registrationId: 'registration' },
      federatedMtlsCommonName: '<b>client</b>',
      approvalBrokers: [{ messagingServiceId: 'service-1', msgVpnName: 'vpn-1' }, { messagingServiceId: 'service-2' }],
    });
    const CLOSED_BY_SOLACE = (): Subscription => ({
      ...NOT_FOUND_MTLS(),
      status: 'CLOSED',
      providerAccess: { status: 'REVOKED', closedBySolace: 'REVOKED' },
    });

    const initSolace = async (subscription: Subscription, api: GenericApi = SOLACE_API, permissions?: string[]) => {
      await initComponent({ subscription, api, permissions });
      expectApiKeyListGet();
      fixture.detectChanges();
    };
    const buttons = (text: string) => loader.getAllHarnesses(MatButtonHarness.with({ text }));
    const openDialog = async (button: string, id: string) => {
      await (await buttons(button))[0].click();
      return rootLoader.getHarness(MatDialogHarness.with({ selector: `#${id}` }));
    };
    const confirm = async (button: string, id: string, confirmButton: string) => {
      const dialog = await openDialog(button, id);
      await (await dialog.getHarness(MatButtonHarness.with({ text: confirmButton }))).click();
    };
    const recreate = () => confirm('Recreate in Solace', 'confirmRecreateSubscriptionDialog', 'Recreate');
    const release = () => confirm('Release', 'confirmReleaseSubscriptionDialog', 'Release');
    const close = () => confirm('Close subscription', 'confirmCloseSubscriptionDialog', 'Close');
    const FLAGGED = (): Subscription => ({
      ...BASIC_SUBSCRIPTION(),
      providerAccess: { status: 'REVOKED' },
      endedBeforeUpgrade: true,
    });
    const dismissDialog = async () => {
      await (await buttons('Dismiss flag'))[0].click();
      return rootLoader.getHarness(MatDialogHarness.with({ selector: '#dismissUpgradeFlagDialog' }));
    };
    const dismissButton = (dialog: MatDialogHarness) => dialog.getHarness(MatButtonHarness.with({ text: 'Dismiss flag' }));
    const dismiss = async () => {
      const dialog = await dismissDialog();
      await (await dialog.getHarness(MatInputHarness)).setValue('Checked with the owner');
      await (await dismissButton(dialog)).click();
    };
    const expectAction = (action: string) =>
      httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${SUBSCRIPTION_ID}/${action}`,
        method: 'POST',
      });
    const expectReload = (subscription: Subscription, api: GenericApi = SOLACE_API) => {
      expectApiSubscriptionGet(subscription);
      expectApiKeyListGet();
      expectApiGet(api);
      fixture.detectChanges();
    };
    const text = (testId: string): string | undefined =>
      fixture.nativeElement.querySelector(`[data-testid="${testId}"]`)?.textContent.replace(/\s+/g, ' ').trim();

    it('should name the client username and the Message VPNs before recreating an mTLS access', async () => {
      await initSolace(NOT_FOUND_MTLS());
      const content = await (await openDialog('Recreate in Solace', 'confirmRecreateSubscriptionDialog')).getContentText();
      expect(content).toContain('Client username (certificate CN): <b>client</b>');
      expect(content).toContain('Message VPNs: vpn-1, Message VPN of service-2 (could not be loaded)');
      expect(content).toContain('An existing broker client username with this CN is taken over');
      expect(content).toContain('sent later, to the Message VPNs the product has at that time');
      expect(content).toContain('Closing the subscription stops it');
      expect(content).toContain('"Close in Gravitee only"');
    });

    it.each<[string, Partial<Subscription>]>([
      ['are absent', { approvalBrokers: undefined, unavailableFacts: ['APPROVAL_BROKERS'] }],
      ['are empty', { approvalBrokers: [] }],
    ])('should say that the Message VPNs could not be loaded when they %s', async (_, missing) => {
      await initSolace({ ...NOT_FOUND_MTLS(), ...missing });
      const content = await (await openDialog('Recreate in Solace', 'confirmRecreateSubscriptionDialog')).getContentText();
      expect(content).toContain('Message VPNs: could not be loaded');
    });

    it('should say that the client username could not be loaded before recreating', async () => {
      await initSolace({ ...NOT_FOUND_MTLS(), federatedMtlsCommonName: undefined });
      const content = await (await openDialog('Recreate in Solace', 'confirmRecreateSubscriptionDialog')).getContentText();
      expect(content).toContain('Client username (certificate CN): could not be loaded');
    });

    it('should not speak of a client username before recreating another access', async () => {
      await initSolace({ ...NOT_FOUND_MTLS(), plan: { id: 'plan', name: 'Plan', security: { type: 'OAUTH2' } } });
      const content = await (await openDialog('Recreate in Solace', 'confirmRecreateSubscriptionDialog')).getContentText();
      expect(content).toContain('sends the access request of this subscription to Solace again');
      expect(content).not.toContain('username');
      expect(content).not.toContain('Message VPN');
    });

    it('should send nothing when the recreation is cancelled', async () => {
      await initSolace(NOT_FOUND_MTLS());
      const dialog = await openDialog('Recreate in Solace', 'confirmRecreateSubscriptionDialog');
      await (await dialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }))).click();
      httpTestingController.expectNone(req => req.method === 'POST');
      expect(await (await buttons('Recreate in Solace'))[0].isDisabled()).toEqual(false);
    });

    it('should recreate the access and read the subscription again', async () => {
      await initSolace(NOT_FOUND_MTLS());
      await recreate();
      const req = expectAction('_recreate');
      expect(await (await buttons('Recreate in Solace'))[0].isDisabled()).toEqual(true);
      expect(await (await buttons('Close subscription'))[0].isDisabled()).toEqual(true);

      req.flush(NOT_FOUND_MTLS());
      expect(fakeSnackBarService.success).toHaveBeenCalledWith('Access recreated in Solace');
      expectReload({ ...NOT_FOUND_MTLS(), providerAccess: { status: 'UNKNOWN' } });
      expect(await buttons('Recreate in Solace')).toHaveLength(0);
      expect(await (await buttons('Close subscription'))[0].isDisabled()).toEqual(false);
    });

    it('should say that the recreation is on hold, why and since when', async () => {
      const held: Subscription = {
        ...NOT_FOUND_MTLS(),
        approvalHold: { reason: 'Basic authentication is enabled', since: new Date('2026-12-02T10:00:00Z') },
      };
      await initSolace(NOT_FOUND_MTLS());
      await recreate();
      expectAction('_recreate').flush(held, { status: 202, statusText: 'Accepted' });
      expect(fakeSnackBarService.success).toHaveBeenCalledWith('Recreation on hold: the subscription stays accepted');
      expectReload(held);
      expect(text('approval-check-hold')).toContain('Basic authentication is enabled');
      expect(text('approval-check-hold')).toContain('Dec 2, 2026');
    });

    it('should show why a recreation is refused and offer it again', async () => {
      await initSolace(NOT_FOUND_MTLS());
      await recreate();
      expectAction('_recreate').flush({ message: 'Already being recreated' }, { status: 400, statusText: 'Bad Request' });
      expect(fakeSnackBarService.error).toHaveBeenCalledWith('Already being recreated');
      expect(text('solace-result-unknown')).toBeUndefined();
      expect(await (await buttons('Recreate in Solace'))[0].isDisabled()).toEqual(false);
    });

    it.each<[string, Partial<Subscription>]>([
      ['found in Solace', { providerAccess: { status: 'GRANTED' } }],
      ['paused', { status: 'PAUSED' }],
      ['with an identity not confirmed', { metadata: { registrationId: 'registration' } }],
      ['with no registration', { metadata: { identityConfirmed: 'true', registrationId: ' ' } }],
      ['with no metadata', { metadata: undefined }],
      ['of the Kubernetes operator', { origin: 'KUBERNETES' }],
    ])('should not offer to recreate the access of a subscription %s', async (_, subscription) => {
      await initSolace({ ...NOT_FOUND_MTLS(), ...subscription });
      expect(await buttons('Recreate in Solace')).toHaveLength(0);
    });

    it('should offer no Solace action on a federated API of another provider', async () => {
      const api = fakeApiFederated({
        id: API_ID,
        originContext: { origin: 'INTEGRATION', integrationId: 'integration', integrationName: 'AWS', provider: 'aws-api-gateway' },
      });
      await initSolace(NOT_FOUND_MTLS(), api);
      expect(await buttons('Recreate in Solace')).toHaveLength(0);
    });

    it('should offer no Release on a federated API of another provider', async () => {
      await initSolace(CLOSED_BY_SOLACE(), fakeApiV4({ id: API_ID }));
      expect(await buttons('Release')).toHaveLength(0);
    });

    it('should release the access of a subscription closed by Solace and keep the warning until dismissed', async () => {
      await initSolace(CLOSED_BY_SOLACE());
      await release();
      expectAction('_release').flush({
        ...CLOSED_BY_SOLACE(),
        deletionWarning: { messageVpns: ['vpn-1', 'vpn-2'], computed: true, message: 'The username may be deleted' },
      });
      expect(fakeSnackBarService.success).toHaveBeenCalledWith('Access released');
      expectReload({ ...CLOSED_BY_SOLACE(), providerAccess: { closedBySolace: 'REVOKED', releasedAt: new Date() } });

      expect(await buttons('Release')).toHaveLength(0);
      expect(text('solace-deletion-warning')).toContain('The username may be deleted');
      expect(text('solace-deletion-warning')).toContain('Message VPNs: vpn-1, vpn-2');

      await (await buttons('Dismiss warning'))[0].click();
      expect(text('solace-deletion-warning')).toBeUndefined();
    });

    it.each<[string, Partial<Subscription>]>([
      ['not closed by Solace', { providerAccess: { status: 'GRANTED' } }],
      ['already released', { providerAccess: { closedBySolace: 'REVOKED', releasedAt: new Date() } }],
      ['whose access is deleted', { providerAccess: { closedBySolace: 'REVOKED', deletionState: 'DONE' } }],
      ['of the Kubernetes operator', { origin: 'KUBERNETES' }],
      ['still accepted', { status: 'ACCEPTED' }],
    ])('should not offer to release a subscription %s', async (_, subscription) => {
      await initSolace({ ...CLOSED_BY_SOLACE(), ...subscription });
      expect(await buttons('Release')).toHaveLength(0);
    });

    it('should dismiss the upgrade flag with a reason and read the subscription again', async () => {
      await initSolace(FLAGGED());
      await dismiss();
      const req = expectAction('_dismiss-upgrade-flag');
      expect(req.request.body).toEqual({ reason: 'Checked with the owner' });
      expect(await (await buttons('Dismiss flag'))[0].isDisabled()).toEqual(true);

      req.flush({ ...FLAGGED(), endedBeforeUpgrade: undefined });
      expect(fakeSnackBarService.success).toHaveBeenCalledWith('Flag dismissed');
      expectReload({ ...FLAGGED(), endedBeforeUpgrade: undefined });
      expect(await buttons('Dismiss flag')).toHaveLength(0);
    });

    it.each([
      ['', true],
      ['  ', true],
      ['a'.repeat(1001), true],
      ['a'.repeat(1000), false],
    ])('should ask for a reason of 1 to 1000 characters to dismiss the flag (case %#)', async (reason, refused) => {
      await initSolace(FLAGGED());
      const dialog = await dismissDialog();
      await (await dialog.getHarness(MatInputHarness)).setValue(reason);
      expect(await (await dismissButton(dialog)).isDisabled()).toEqual(refused);
    });

    it('should send nothing when the dismissal of the flag is cancelled', async () => {
      await initSolace(FLAGGED());
      const dialog = await dismissDialog();
      await (await dialog.getHarness(MatInputHarness)).setValue('Checked with the owner');
      await (await dialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }))).click();
      httpTestingController.expectNone(req => req.method === 'POST');
      expect(await (await buttons('Dismiss flag'))[0].isDisabled()).toEqual(false);
    });

    it('should show why the dismissal of the flag is refused', async () => {
      await initSolace(FLAGGED());
      await dismiss();
      expectAction('_dismiss-upgrade-flag').flush({ message: 'No flag to dismiss' }, { status: 400, statusText: 'Bad Request' });
      expect(fakeSnackBarService.error).toHaveBeenCalledWith('No flag to dismiss');
      expect(await (await buttons('Dismiss flag'))[0].isDisabled()).toEqual(false);
    });

    it('should offer to dismiss the flag of a subscription of the Kubernetes operator', async () => {
      await initSolace({ ...FLAGGED(), origin: 'KUBERNETES' });
      expect(await buttons('Dismiss flag')).toHaveLength(1);
    });

    it('should not offer to dismiss a flag that is absent', async () => {
      await initSolace({ ...FLAGGED(), endedBeforeUpgrade: undefined });
      expect(await buttons('Dismiss flag')).toHaveLength(0);
    });

    it('should not offer to dismiss the flag to a user who cannot update subscriptions', async () => {
      await initSolace(FLAGGED(), SOLACE_API, ['api-subscription-r']);
      expect(await buttons('Dismiss flag')).toHaveLength(0);
    });

    it('should not offer to dismiss a flag on a federated API of another provider', async () => {
      await initSolace(FLAGGED(), fakeApiV4({ id: API_ID }));
      expect(await buttons('Dismiss flag')).toHaveLength(0);
    });

    it('should offer no action to a user who cannot update subscriptions', async () => {
      await initSolace(CLOSED_BY_SOLACE(), SOLACE_API, ['api-subscription-r']);
      expect(await buttons('Release')).toHaveLength(0);
    });

    it.each<[string, string, string, () => Subscription]>([
      ['closing', 'Close subscription', 'confirmCloseSubscriptionDialog', NOT_FOUND_MTLS],
      ['releasing', 'Release', 'confirmReleaseSubscriptionDialog', CLOSED_BY_SOLACE],
    ])('should say what happens to the broker client username before %s an mTLS subscription', async (_, button, id, subscription) => {
      await initSolace(subscription());
      const content = await (await openDialog(button, id)).getContentText();
      expect(content).toContain('The broker client username <b>client</b> may be deleted');
      expect(content).toContain('Anything else using it on the same Message VPN loses access');
      expect(content).toContain('Check the broker first');
      expect(content).not.toContain('vpn-1');
    });

    it.each<[string, string, string, () => Subscription]>([
      ['closing', 'Close subscription', 'confirmCloseSubscriptionDialog', NOT_FOUND_MTLS],
      ['releasing', 'Release', 'confirmReleaseSubscriptionDialog', CLOSED_BY_SOLACE],
    ])('should not speak of a client username before %s another subscription', async (_, button, id, subscription) => {
      await initSolace({ ...subscription(), plan: { id: 'plan', name: 'Plan', security: { type: 'OAUTH2' } } });
      expect(await (await openDialog(button, id)).getContentText()).not.toContain('username');
    });

    it('should say that the Message VPNs of a deletion warning could not be computed', async () => {
      await initSolace(NOT_FOUND_MTLS());
      await close();
      expectAction('_close').flush({
        ...NOT_FOUND_MTLS(),
        deletionWarning: { messageVpns: [], computed: false, message: 'The username may be deleted' },
      });
      expectReload({ ...NOT_FOUND_MTLS(), status: 'CLOSED' });
      expect(text('solace-deletion-warning')).toContain('Message VPNs: could not be computed');
    });

    it.each<[string, () => Promise<void>, string, string, () => Subscription]>([
      ['a recreation', recreate, '_recreate', 'Recreate in Solace', NOT_FOUND_MTLS],
      ['a release', release, '_release', 'Release', CLOSED_BY_SOLACE],
      ['a close', close, '_close', 'Close subscription', NOT_FOUND_MTLS],
      ['a dismissal', dismiss, '_dismiss-upgrade-flag', 'Dismiss flag', FLAGGED],
    ])('should read the state again when the reply to %s is lost', async (_, act, action, button, subscription) => {
      await initSolace(subscription());
      await act();
      expectAction(action).error(new ProgressEvent('error'));
      fixture.detectChanges();
      expect(text('solace-result-unknown')).toContain('The result is not known');
      expect(text('solace-result-unknown')).toContain('Reading the state again');
      expect(await (await buttons(button))[0].isDisabled()).toEqual(true);

      expectReload(subscription());
      expect(text('solace-result-unknown')).toContain('The state shown was read after the action was sent');
      expect(await (await buttons(button))[0].isDisabled()).toEqual(false);
      expect(fakeSnackBarService.error).not.toHaveBeenCalled();
    });

    it.each([502, 503, 504])('should take a %s with no message for a lost reply, and forget it at the next action', async status => {
      await initSolace(NOT_FOUND_MTLS());
      await recreate();
      expectAction('_recreate').flush('<html></html>', { status, statusText: 'Gateway' });
      expectReload(NOT_FOUND_MTLS());
      expect(text('solace-result-unknown')).toBeDefined();

      await recreate();
      expectAction('_recreate').flush({ message: 'Agent not connected' }, { status, statusText: 'Gateway' });
      fixture.detectChanges();
      expect(fakeSnackBarService.error).toHaveBeenCalledWith('Agent not connected');
      expect(text('solace-result-unknown')).toBeUndefined();
    });

    it('should close and show the error of a lost reply as before on another API', async () => {
      await initSolace({ ...NOT_FOUND_MTLS(), providerAccess: undefined }, fakeApiV4({ id: API_ID }));
      const dialog = await openDialog('Close subscription', 'confirmCloseSubscriptionDialog');
      expect(await dialog.getContentText()).not.toContain('username');
      await (await dialog.getHarness(MatButtonHarness.with({ text: 'Close' }))).click();
      const req = expectAction('_close');
      expect(await (await buttons('Close subscription'))[0].isDisabled()).toEqual(false);
      req.error(new ProgressEvent('error'));
      expect(fakeSnackBarService.error).toHaveBeenCalledTimes(1);
      expect(text('solace-result-unknown')).toBeUndefined();
    });

    describe('Close in Gravitee only', () => {
      const BUTTON = 'Close in Gravitee only';
      const DIALOG_ID = 'confirmCloseInGraviteeOnlyDialog';
      const PERMISSIONS = ['api-subscription-r', 'api-subscription-u', 'environment-federated_subscription-u'];
      const AWS_API = fakeApiFederated({
        id: API_ID,
        originContext: { origin: 'INTEGRATION', integrationId: 'integration', integrationName: 'AWS', provider: 'aws-api-gateway' },
      });
      const ANSWER = (closed: boolean) => ({
        closed,
        warning: 'The access <i>may</i> remain',
        accessRequests: [{ subscriptionId: 'sub-1', registrationId: 'reg-1', accessRequestId: 'ar-1', identityConfirmed: true }],
      });
      const REMAINING = 'sub-1 (registration reg-1, access request ar-1)';

      const expectClose = (acknowledged: boolean) => {
        const req = expectAction('_close-in-gravitee-only');
        expect(req.request.body).toEqual({ acknowledged });
        return req;
      };
      const dialog = () => rootLoader.getHarness(MatDialogHarness.with({ selector: `#${DIALOG_ID}` }));
      const answer = async (button: string) => (await (await dialog()).getHarness(MatButtonHarness.with({ text: button }))).click();
      const ask = async () => {
        await (await buttons(BUTTON))[0].click();
        expectClose(false).flush(ANSWER(false));
        fixture.detectChanges();
      };

      it.each<[string, Partial<Subscription>, GenericApi, string[], number]>([
        ['an accepted subscription', {}, SOLACE_API, PERMISSIONS, 1],
        ['a paused subscription', { status: 'PAUSED' }, SOLACE_API, PERMISSIONS, 1],
        ['a federated API of another provider', {}, AWS_API, PERMISSIONS, 1],
        ['a pending subscription', { status: 'PENDING' }, SOLACE_API, PERMISSIONS, 0],
        ['a closed subscription', { status: 'CLOSED' }, SOLACE_API, PERMISSIONS, 0],
        ['a subscription of the Kubernetes operator', { origin: 'KUBERNETES' }, SOLACE_API, PERMISSIONS, 0],
        ['an API that is not federated', {}, fakeApiV4({ id: API_ID }), PERMISSIONS, 0],
        ['a user without the dedicated permission', {}, SOLACE_API, ['api-subscription-r', 'api-subscription-u'], 0],
        [
          'a user who only reads federated subscriptions',
          {},
          SOLACE_API,
          ['api-subscription-r', 'api-subscription-u', 'environment-federated_subscription-r'],
          0,
        ],
        ['a user who cannot update the subscription', {}, SOLACE_API, ['api-subscription-r', 'environment-federated_subscription-u'], 0],
      ])('should be offered as expected for %s', async (_, subscription, api, permissions, expected) => {
        await initSolace({ ...NOT_FOUND_MTLS(), ...subscription }, api, permissions);
        expect(await buttons(BUTTON)).toHaveLength(expected);
      });

      it('should show what the API returns when the dialog opens, and read it again the next time', async () => {
        await initSolace(NOT_FOUND_MTLS(), SOLACE_API, PERMISSIONS);
        await (await buttons(BUTTON))[0].click();
        const req = expectClose(false);
        expect(await (await buttons(BUTTON))[0].isDisabled()).toEqual(true);
        req.flush(ANSWER(false));

        const content = await (await dialog()).getContentText();
        expect(content).toContain('The access <i>may</i> remain');
        expect(content).toContain(REMAINING);
        expect(content).toContain('This list is as of now');

        await answer('Cancel');
        expect(await rootLoader.getAllHarnesses(MatDialogHarness)).toHaveLength(0);
        expect(await (await buttons(BUTTON))[0].isDisabled()).toEqual(false);
        httpTestingController.expectNone(r => r.method === 'POST');

        await ask();
        expect(await (await dialog()).getContentText()).toContain(REMAINING);
      });

      it('should close once confirmed and keep what remains until dismissed', async () => {
        await initSolace(NOT_FOUND_MTLS(), SOLACE_API, PERMISSIONS);
        await ask();
        await answer(BUTTON);
        expectClose(true).flush(ANSWER(true));
        expect(fakeSnackBarService.success).toHaveBeenCalledWith('Subscription closed in Gravitee only');
        expectReload({ ...NOT_FOUND_MTLS(), status: 'CLOSED' });

        expect(await buttons(BUTTON)).toHaveLength(0);
        expect(text('closed-in-gravitee-only')).toContain('The access <i>may</i> remain');
        expect(text('closed-in-gravitee-only')).toContain(REMAINING);

        await (await buttons('Dismiss list'))[0].click();
        expect(text('closed-in-gravitee-only')).toBeUndefined();
      });

      it('should show the refusal of the API on click', async () => {
        await initSolace(NOT_FOUND_MTLS(), SOLACE_API, PERMISSIONS);
        await (await buttons(BUTTON))[0].click();
        expectClose(false).flush({ message: 'Close it instead' }, { status: 400, statusText: 'Bad Request' });

        expect(fakeSnackBarService.error).toHaveBeenCalledWith('Close it instead');
        expect(await rootLoader.getAllHarnesses(MatDialogHarness)).toHaveLength(0);
        expect(await (await buttons(BUTTON))[0].isDisabled()).toEqual(false);
      });

      it('should show the refusal of the API on confirmation', async () => {
        await initSolace(NOT_FOUND_MTLS(), SOLACE_API, PERMISSIONS);
        await ask();
        await answer(BUTTON);
        expectClose(true).flush({ message: 'Close it instead' }, { status: 400, statusText: 'Bad Request' });

        expect(fakeSnackBarService.error).toHaveBeenCalledWith('Close it instead');
        expect(text('closed-in-gravitee-only')).toBeUndefined();
        expect(await (await buttons(BUTTON))[0].isDisabled()).toEqual(false);
      });

      it('should not doubt the state when the reply lost is the one that changes nothing', async () => {
        await initSolace(NOT_FOUND_MTLS(), SOLACE_API, PERMISSIONS);
        await (await buttons(BUTTON))[0].click();
        expectClose(false).error(new ProgressEvent('error'));
        fixture.detectChanges();

        expect(fakeSnackBarService.error).toHaveBeenCalledTimes(1);
        expect(text('solace-result-unknown')).toBeUndefined();
        expect(await (await buttons(BUTTON))[0].isDisabled()).toEqual(false);
      });

      it.each<[string, GenericApi]>([
        ['Solace', SOLACE_API],
        ['another provider', AWS_API],
      ])('should read the state again when the reply to the confirmation is lost, with %s', async (_, api) => {
        await initSolace(NOT_FOUND_MTLS(), api, PERMISSIONS);
        await ask();
        await answer(BUTTON);
        expectClose(true).error(new ProgressEvent('error'));
        fixture.detectChanges();
        expect(text('solace-result-unknown')).toContain('Reading the state again');
        expect(await (await buttons(BUTTON))[0].isDisabled()).toEqual(true);

        expectReload(NOT_FOUND_MTLS(), api);
        expect(text('solace-result-unknown')).toContain('The state shown was read after the action was sent');
        expect(await (await buttons(BUTTON))[0].isDisabled()).toEqual(false);
        expect(fakeSnackBarService.error).not.toHaveBeenCalled();
      });
    });
  });

  describe('validate subscription', () => {
    let pendingSubscription: Subscription;

    beforeEach(() => {
      pendingSubscription = BASIC_SUBSCRIPTION('EXCLUSIVE');
      pendingSubscription.status = 'PENDING';
    });

    it('should validate without any extra information', async () => {
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.validateBtnIsVisible()).toEqual(true);

      await harness.openValidateDialog();

      const validateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#validateSubscriptionDialog' }),
      );
      expect(await validateDialog.getTitleText()).toEqual('Validate your subscription');

      const validateBtn = await validateDialog.getHarness(MatButtonHarness.with({ text: 'Validate' }));
      expect(await validateBtn.isDisabled()).toEqual(false);
      await validateBtn.click();

      expectApiSubscriptionValidate(SUBSCRIPTION_ID, {}, BASIC_SUBSCRIPTION());

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet();
      expectApiGet();
    });

    it('should validate a federated Subscription', async () => {
      await initComponent({ subscription: pendingSubscription, api: fakeApiFederated({ id: API_ID }), canUseCustomApiKey: true });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.validateBtnIsVisible()).toEqual(true);

      await harness.openValidateDialog();

      const validateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        ApiPortalSubscriptionValidateDialogHarness,
      );
      const datePicker = await validateDialog.getHarnessOrNull(MatInputHarness.with({ selector: '[formControlName="dateTimeRange"]' }));
      expect(datePicker).toBeNull(); // no validation period for federated subscription

      expect(await validateDialog.isCustomApiKeyInputDisplayed()).toBeFalsy(); // no custom API Key for federated subscription

      const validateBtn = await validateDialog.getHarness(MatButtonHarness.with({ text: 'Validate' }));
      await validateBtn.click();

      expectApiSubscriptionValidate(SUBSCRIPTION_ID, {}, BASIC_SUBSCRIPTION());

      expect(fakeSnackBarService.success).toHaveBeenCalledWith('Subscription validated');

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet();
      expectApiGet();
    });

    it.each([
      {
        case: 'with the reason given by the integration agent',
        publisherMessage: 'The agent of this integration does not support subscription form values.',
        expectedError: 'Subscription rejected: The agent of this integration does not support subscription form values.',
      },
      {
        case: 'without a reason',
        publisherMessage: undefined,
        expectedError: 'Subscription rejected',
      },
    ])('should show an error when the subscription is rejected on validation $case', async ({ publisherMessage, expectedError }) => {
      const rejectedSubscription: Subscription = { ...BASIC_SUBSCRIPTION('EXCLUSIVE', 'REJECTED'), publisherMessage };
      await initComponent({ subscription: pendingSubscription, api: fakeApiFederated({ id: API_ID }) });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openValidateDialog();

      const validateDialog = await rootLoader.getHarness(ApiPortalSubscriptionValidateDialogHarness);
      const validateBtn = await validateDialog.getHarness(MatButtonHarness.with({ text: 'Validate' }));
      await validateBtn.click();

      expectApiSubscriptionValidate(SUBSCRIPTION_ID, {}, rejectedSubscription);

      expect(fakeSnackBarService.error).toHaveBeenCalledTimes(1);
      expect(fakeSnackBarService.error).toHaveBeenCalledWith(expectedError);
      expect(fakeSnackBarService.success).not.toHaveBeenCalled();

      expectApiSubscriptionGet(rejectedSubscription);
      expectApiKeyListGet();
      expectApiGet();
    });

    it('should validate with extra information', async () => {
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openValidateDialog();

      const validateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        ApiPortalSubscriptionValidateDialogHarness,
      );

      const datePicker = await validateDialog.getHarness(MatInputHarness.with({ selector: '[formControlName="dateTimeRange"]' }));

      expect(await datePicker.getValue()).toEqual('');
      await datePicker.setValue('1/1/2080 12:00 AM - 1/2/2080 12:00 AM');

      const message = await validateDialog.getHarness(MatInputHarness.with({ selector: '#subscription-message' }));
      expect(await message.getValue()).toEqual('');
      await message.setValue('A great new message');

      expect(await validateDialog.getCustomApiKey()).toEqual('');
      await validateDialog.setCustomApiKey('12345678');
      expectApiSubscriptionVerify(true, '12345678');

      const validateBtn = await validateDialog.getHarness(MatButtonHarness.with({ text: 'Validate' }));
      await validateBtn.click();

      expectApiSubscriptionValidate(
        SUBSCRIPTION_ID,
        {
          customApiKey: '12345678',
          reason: 'A great new message',
          startingAt: new Date('01/01/2080'),
          endingAt: new Date('01/02/2080'),
        },
        BASIC_SUBSCRIPTION(),
      );

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet();
      expectApiGet();
    });
    it('should validate with sharedApiKeyMode and cannot use custom key', async () => {
      pendingSubscription.application.apiKeyMode = 'SHARED';
      await initComponent({ subscription: pendingSubscription, canUseCustomApiKey: false });
      expectApiKeyListGet();

      await validateInformation(false);
    });
    it('should validate without sharedKeyMode and can use custom key', async () => {
      pendingSubscription.application.apiKeyMode = 'UNSPECIFIED';
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();

      await validateInformation(true);
    });
    it('should validate without sharedKeyMode and cannot use custom key', async () => {
      await initComponent({ subscription: pendingSubscription, canUseCustomApiKey: false });
      expectApiKeyListGet();

      await validateInformation(false);
    });
    it('should validate with sharedApiKeyMode and can use custom key', async () => {
      pendingSubscription.application.apiKeyMode = 'SHARED';
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();

      await validateInformation(false);
    });
    it('should not validate on cancel', async () => {
      pendingSubscription.application.apiKeyMode = 'SHARED';
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openValidateDialog();

      const validateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#validateSubscriptionDialog' }),
      );
      const cancelBtn = await validateDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();
    });
    it('should not show custom key field if not API_KEY', async () => {
      const jwtSubscription: Subscription = { ...pendingSubscription };
      jwtSubscription.plan.security.type = 'JWT';
      await initComponent({ subscription: jwtSubscription });
      expectApiKeyListGet();
      await validateInformation(false);
    });
    it('should show custom key field if API_KEY', async () => {
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();
      await validateInformation(true);
    });

    it.each(['PENDING', 'CLOSED', 'PAUSED', 'RESUMED'])(
      'should display error snackbar if validation status is %s ',
      async (status: SubscriptionStatus) => {
        await initComponent({ subscription: pendingSubscription, api: fakeApiFederated({ id: API_ID }), canUseCustomApiKey: true });
        expectApiKeyListGet();

        const harness = await loader.getHarness(ApiSubscriptionEditHarness);
        expect(await harness.validateBtnIsVisible()).toEqual(true);

        await harness.openValidateDialog();

        const validateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
          ApiPortalSubscriptionValidateDialogHarness,
        );
        const datePicker = await validateDialog.getHarnessOrNull(MatInputHarness.with({ selector: '[formControlName="dateTimeRange"]' }));
        expect(datePicker).toBeNull(); // no validation period for federated subscription

        expect(await validateDialog.isCustomApiKeyInputDisplayed()).toBeFalsy(); // no custom API Key for federated subscription

        const validateBtn = await validateDialog.getHarness(MatButtonHarness.with({ text: 'Validate' }));
        await validateBtn.click();

        expectApiSubscriptionValidate(SUBSCRIPTION_ID, {}, BASIC_SUBSCRIPTION('UNSPECIFIED', status));

        expect(fakeSnackBarService.error).toHaveBeenCalledWith('Subscription ' + status.toLowerCase());

        expectApiSubscriptionGet(BASIC_SUBSCRIPTION('UNSPECIFIED', status));
        expectApiKeyListGet();
        expectApiGet();
      },
    );

    const validateInformation = async (apiKeyInputIsPresent: boolean) => {
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openValidateDialog();

      const validateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarnessOrNull(
        ApiPortalSubscriptionValidateDialogHarness,
      );

      expect(validateDialog).toBeTruthy();
      expect(await validateDialog.isCustomApiKeyInputDisplayed()).toEqual(apiKeyInputIsPresent);

      await validateDialog.validateSubscription();

      expectApiSubscriptionValidate(SUBSCRIPTION_ID, {}, BASIC_SUBSCRIPTION());

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet();
      expectApiGet();
    };
  });

  describe('reject subscription', () => {
    beforeEach(async () => {
      const pendingSubscription = BASIC_SUBSCRIPTION();
      pendingSubscription.status = 'PENDING';

      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet();
    });
    it('should reject subscription with no reason specified', async () => {
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.rejectBtnIsVisible()).toEqual(true);

      await harness.openRejectDialog();

      const rejectDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#rejectSubscriptionDialog' }),
      );
      expect(await rejectDialog.getTitleText()).toEqual('Reject your subscription');

      const rejectBtn = await rejectDialog.getHarness(MatButtonHarness.with({ text: 'Reject' }));
      expect(await rejectBtn.isDisabled()).toEqual(false);
      await rejectBtn.click();

      expectApiSubscriptionReject(SUBSCRIPTION_ID, '', BASIC_SUBSCRIPTION());

      const rejectedSubscription = BASIC_SUBSCRIPTION();
      rejectedSubscription.status = 'REJECTED';
      expectApiSubscriptionGet(rejectedSubscription);
      expectApiKeyListGet();
      expectApiGet();
    });
    it('should reject subscription with reason specified', async () => {
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openRejectDialog();

      const rejectDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#rejectSubscriptionDialog' }),
      );

      const formField = await rejectDialog.getHarness(MatInputHarness);
      await formField.setValue('A really great reason');

      const rejectBtn = await rejectDialog.getHarness(MatButtonHarness.with({ text: 'Reject' }));
      expect(await rejectBtn.isDisabled()).toEqual(false);
      await rejectBtn.click();

      expectApiSubscriptionReject(SUBSCRIPTION_ID, 'A really great reason', BASIC_SUBSCRIPTION());

      const rejectedSubscription = BASIC_SUBSCRIPTION();
      rejectedSubscription.status = 'REJECTED';
      expectApiSubscriptionGet(rejectedSubscription);
      expectApiKeyListGet();
      expectApiGet();
    });
    it('should not reject subscription on cancel', async () => {
      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openRejectDialog();

      const rejectDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#rejectSubscriptionDialog' }),
      );
      const cancelBtn = await rejectDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();
    });
  });

  describe('renew API Key', () => {
    it('should not be possible with no API Keys', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [], undefined, undefined, 0);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.renewApiKeyBtnIsVisible()).toEqual(false);
    });
    it('should not be possible if subscription is not accepted', async () => {
      const pendingSubscription = BASIC_SUBSCRIPTION();
      pendingSubscription.status = 'PENDING';

      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet(SUBSCRIPTION_ID);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.renewApiKeyBtnIsVisible()).toEqual(false);
    });
    it('should not be possible with shareApiKeys enabled', async () => {
      await initComponent({ subscription: BASIC_SUBSCRIPTION('SHARED') });
      expectApiKeyListGet(SUBSCRIPTION_ID);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.renewApiKeyBtnIsVisible()).toEqual(false);
    });
    it('should state the configured previous key expiry in the renew dialog', async () => {
      await initComponent({ canUseCustomApiKey: false, previousKeyExpiry: 'P14D' });
      expectApiKeyListGet(SUBSCRIPTION_ID);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openRenewApiKeyDialog();

      const renewDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#renewApiKeysDialog' }),
      );
      expect(await renewDialog.getContentText()).toContain('Your previous API Key will be no longer valid in 14 days!');
    });

    it('should renew API Key without customApiKey enabled', async () => {
      await initComponent({ canUseCustomApiKey: false });
      expectApiKeyListGet(SUBSCRIPTION_ID);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.renewApiKeyBtnIsVisible()).toEqual(true);
      expect(await harness.getApiKeyByRowIndex(0)).toContain('49765a30-659b-4284-b65a-30659be28431');

      await harness.openRenewApiKeyDialog();

      const renewDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#renewApiKeysDialog' }),
      );
      expect(await renewDialog.getTitleText()).toEqual('Renew your API Key');

      await renewDialog
        .getHarness(ApiKeyValidationHarness)
        .then(_ => fail('ApiKeyValidationComponent should not be present'))
        .catch(err => expect(err).toBeTruthy());

      const renewBtn = await renewDialog.getHarness(MatButtonHarness.with({ text: 'Renew' }));
      expect(await renewBtn.isDisabled()).toEqual(false);

      await renewBtn.click();
      expectApiKeyRenew(SUBSCRIPTION_ID, '', fakeApiKey({ id: 'renewed-api-key' }));

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ key: 'renewed-api-key' })]);
      expectApiGet();
    });
    it('should renew API Key with customApiKey enabled', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: 'my-api-key', key: 'old-key' })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.getApiKeyByRowIndex(0)).toContain('old-key');
      await harness.openRenewApiKeyDialog();

      const renewDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#renewApiKeysDialog' }),
      );

      const apiKeyValidation = await renewDialog.getHarness(ApiKeyValidationHarness);
      await apiKeyValidation.setInputValue('12345678');

      expectApiSubscriptionVerify(true, '12345678');

      const renewBtn = await renewDialog.getHarness(MatButtonHarness.with({ text: 'Renew' }));
      await renewBtn.click();

      expectApiKeyRenew(SUBSCRIPTION_ID, '12345678', fakeApiKey({ id: 'my-api-key', key: '12345678' }));

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: 'my-api-key', key: '12345678' })]);
      expectApiGet();
    });
    it('should not renew API Key on cancel', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ key: 'my-api-key' })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.openRenewApiKeyDialog();

      const renewDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#renewApiKeysDialog' }),
      );

      const cancelBtn = await renewDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();
    });
  });

  describe('revoke API Key', () => {
    const API_KEY_ID = 'my-api-key-id';
    it('should not appear if shared API Keys is enabled', async () => {
      await initComponent({ subscription: BASIC_SUBSCRIPTION('SHARED') });
      expectApiKeyListGet(SUBSCRIPTION_ID);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness
        .getRevokeApiKeyBtn(0)
        .then(_ => fail('Revoke button should not be visible'))
        .catch(err => expect(err).toBeTruthy());
    });
    it('should not appear if subscription status is pending', async () => {
      const pendingSubscription = BASIC_SUBSCRIPTION();
      pendingSubscription.status = 'PENDING';
      await initComponent({ subscription: pendingSubscription });
      expectApiKeyListGet(SUBSCRIPTION_ID);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness
        .getRevokeApiKeyBtn(0)
        .then(_ => fail('Revoke button should not be visible'))
        .catch(err => expect(err).toBeTruthy());
    });
    it('should not appear if user lacks permissions', async () => {
      await initComponent({ permissions: ['api-subscription-r', 'api-subscription-c', 'api-subscription-d'] });
      expectApiKeyListGet(SUBSCRIPTION_ID);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness
        .getRevokeApiKeyBtn(0)
        .then(_ => fail('Revoke button should not be visible'))
        .catch(err => expect(err).toBeTruthy());
    });
    it('should revoke API Key', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: API_KEY_ID })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      const revokeBtn = await harness.getRevokeApiKeyBtn(0);
      expect(await revokeBtn.isDisabled()).toEqual(false);
      await revokeBtn.click();

      const confirmDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(GioConfirmDialogHarness);
      await confirmDialog.confirm();

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${SUBSCRIPTION_ID}/api-keys/${API_KEY_ID}/_revoke`,
        method: 'POST',
      });
      expect(req.request.body).toEqual({});
      req.flush(fakeApiKey({ id: API_KEY_ID }));

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: API_KEY_ID })]);
      expectApiGet();
    });
    it('should not not revoke API Key on cancel', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: API_KEY_ID })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      const revokeBtn = await harness.getRevokeApiKeyBtn(0);
      await revokeBtn.click();

      const confirmDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(GioConfirmDialogHarness);
      await confirmDialog.cancel();
    });
  });

  describe('change API Key expiration date', () => {
    it('should assign expiration date with no current expiration date', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ expireAt: undefined })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      expect(await harness.getApiKeyEndDateByRowIndex(0)).toEqual('-');

      const expireBtn = await harness.getExpireApiKeyBtn(0);
      expect(await expireBtn.isDisabled()).toEqual(false);
      await expireBtn.click();

      const expireApiKeyDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#expireApiKeyDialog' }),
      );
      expect(await expireApiKeyDialog.getTitleText()).toEqual(`Change your API Key's expiration date`);

      const datepicker = await expireApiKeyDialog.getHarness(MatInputHarness.with({ selector: '[formControlName="expirationDate"]' }));
      expect(await datepicker.getValue()).toEqual('');

      const expireApiKeyBtn = await expireApiKeyDialog.getHarness(MatButtonHarness.with({ text: 'Change expiration date' }));

      expect(await expireApiKeyBtn.isDisabled()).toEqual(true);
      await datepicker.setValue('01/01/2080, 12:00 AM');

      expect(await expireApiKeyBtn.isDisabled()).toEqual(false);
      await expireApiKeyBtn.click();

      const endingAt: Date = new Date('01/01/2080');
      expectApiKeyUpdate(SUBSCRIPTION_ID, endingAt, fakeApiKey({ expireAt: endingAt }));

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ expireAt: endingAt })]);
      expectApiGet();
      expect(await harness.getApiKeyEndDateByRowIndex(0)).toEqual('Jan 1, 2080, 12:00:00 AM');
    });

    it('should change existing expiration date', async () => {
      const endingAt = new Date('01/01/2080');

      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ expireAt: endingAt })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      const expireBtn = await harness.getExpireApiKeyBtn(0);
      await expireBtn.click();

      const expireApiKeyDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#expireApiKeyDialog' }),
      );

      const datepicker = await expireApiKeyDialog.getHarness(MatInputHarness.with({ selector: '[formControlName="expirationDate"]' }));
      expect(await datepicker.getValue()).toEqual('1/1/2080 12:00 AM');

      const expireApiKeyBtn = await expireApiKeyDialog.getHarness(MatButtonHarness.with({ text: 'Change expiration date' }));

      expect(await expireApiKeyBtn.isDisabled()).toEqual(true);
      await datepicker.setValue('01/02/2080, 12:00 AM');

      expect(await expireApiKeyBtn.isDisabled()).toEqual(false);
      await expireApiKeyBtn.click();

      const newEndingAt: Date = new Date('01/02/2080');

      expectApiKeyUpdate(SUBSCRIPTION_ID, newEndingAt, fakeApiKey({ expireAt: newEndingAt }));

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ expireAt: newEndingAt })]);
      expectApiGet();
      expect(await harness.getApiKeyEndDateByRowIndex(0)).toEqual('Jan 2, 2080, 12:00:00 AM');
    });

    it('should not change expiration date on cancel', async () => {
      await initComponent();
      expectApiKeyListGet();

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness.getExpireApiKeyBtn(0).then(btn => btn.click());

      const changeEndDateDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(
        MatDialogHarness.with({ selector: '#expireApiKeyDialog' }),
      );
      const cancelBtn = await changeEndDateDialog.getHarness(MatButtonHarness.with({ text: 'Cancel' }));
      await cancelBtn.click();
    });
  });

  describe('reactivate API Key', () => {
    const API_KEY_ID = 'my-api-key-id';
    it('should not appear if API Key is valid', async () => {
      await initComponent({ subscription: BASIC_SUBSCRIPTION('SHARED') });
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ expired: false, revoked: false })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      await harness
        .getReactivateApiKeyBtn(0)
        .then(_ => fail('Reactivate button should not be visible'))
        .catch(err => expect(err).toBeTruthy());
    });
    it('should reactivate API Key', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: API_KEY_ID, expired: true, revoked: false })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      const reactivateBtn = await harness.getReactivateApiKeyBtn(0);
      expect(await reactivateBtn.isDisabled()).toEqual(false);
      await reactivateBtn.click();

      const confirmDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(GioConfirmDialogHarness);
      await confirmDialog.confirm();

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${SUBSCRIPTION_ID}/api-keys/${API_KEY_ID}/_reactivate`,
        method: 'POST',
      });
      expect(req.request.body).toEqual({});
      req.flush(fakeApiKey({ id: API_KEY_ID }));

      expectApiSubscriptionGet(BASIC_SUBSCRIPTION());
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: API_KEY_ID })]);
      expectApiGet();
    });
    it('should not not reactivate API Key on cancel', async () => {
      await initComponent();
      expectApiKeyListGet(SUBSCRIPTION_ID, [fakeApiKey({ id: API_KEY_ID, expired: false, revoked: true })]);

      const harness = await loader.getHarness(ApiSubscriptionEditHarness);
      const reactivateBtn = await harness.getReactivateApiKeyBtn(0);
      await reactivateBtn.click();

      const confirmDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(GioConfirmDialogHarness);
      await confirmDialog.cancel();
    });
  });

  describe('PUSH plan subscription', () => {
    const SUBSCRIPTION = fakeSubscription({
      id: SUBSCRIPTION_ID,
      plan: fakeBasePlan({ id: PLAN_ID, mode: 'PUSH', security: undefined }),
      consumerConfiguration: {
        entrypointId: 'webhook',
        channel: 'myChannel',
        entrypointConfiguration: {
          // Simplified object
          callbackUrl: 'https://webhook.site/296b8f8b-fbbe-4516-a016-c44da934b5e0',
        },
      },
    });

    it('should update consumer subscription configuration', async () => {
      await initComponent({
        subscription: SUBSCRIPTION,
      });
      expectApiKeyListGet();

      const apiSubscriptionEditPushConfigCard = await loader.getHarness(SubscriptionEditPushConfigHarness);
      expect(await apiSubscriptionEditPushConfigCard.getContentText()).toContain(
        'https://webhook.site/296b8f8b-fbbe-4516-a016-c44da934b5e0',
      );
      expect(await apiSubscriptionEditPushConfigCard.getContentText()).toContain('myChannel');

      await apiSubscriptionEditPushConfigCard.clickOpenConfigurationButton();

      const apiSubscriptionEditPushConfigDialog = await rootLoader.getHarness(SubscriptionEditPushConfigDialogHarness);

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.org.v2BaseURL}/plugins/entrypoints/${SUBSCRIPTION.consumerConfiguration.entrypointId}/subscription-schema`,
          method: 'GET',
        })
        .flush({ type: 'object', properties: { callbackUrl: { type: 'string' } } });

      expect(await apiSubscriptionEditPushConfigDialog.getChannelValue()).toEqual('myChannel');

      await apiSubscriptionEditPushConfigDialog.setChannelInput('newChannel');
      await apiSubscriptionEditPushConfigDialog.save();

      expectApiSubscriptionGet(SUBSCRIPTION, '');

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${SUBSCRIPTION.id}`,
        method: 'PUT',
      });
      expect(JSON.stringify(req.request.body)).toEqual(
        JSON.stringify({
          ...SUBSCRIPTION,
          consumerConfiguration: {
            ...SUBSCRIPTION.consumerConfiguration,
            channel: 'newChannel',
          },
        }),
      );
    });
  });

  async function initComponent(params?: {
    subscription?: Subscription;
    api?: GenericApi;
    permissions?: string[];
    canUseCustomApiKey?: boolean;
    previousKeyExpiry?: string;
  }) {
    const subscription = params?.subscription ?? BASIC_SUBSCRIPTION('EXCLUSIVE');
    const api = params?.api ?? fakeApiV4({ id: API_ID });
    const permissions = params?.permissions ?? ['api-subscription-r', 'api-subscription-u', 'api-subscription-d'];
    const canUseCustomApiKey = params?.canUseCustomApiKey ?? true;

    await TestBed.overrideProvider(ActivatedRoute, {
      useValue: { snapshot: { params: { apiId: API_ID, subscriptionId: SUBSCRIPTION_ID } } },
    })
      .overrideProvider(GioTestingPermissionProvider, { useValue: permissions })
      .overrideProvider(Constants, {
        useFactory: () => {
          const constants = { ...CONSTANTS_TESTING };
          set(constants, 'env.settings.plan.security', {
            customApiKey: { enabled: canUseCustomApiKey },
            customApiKeyReuse: { enabled: false },
            ...(params?.previousKeyExpiry ? { apiKeyRenewal: { previousKeyExpiry: params.previousKeyExpiry } } : {}),
          });
          return constants;
        },
      })
      .compileComponents();
    fixture = TestBed.createComponent(ApiSubscriptionEditComponent);
    httpTestingController = TestBed.inject(HttpTestingController);
    fixture.detectChanges();

    expectApiSubscriptionGet(subscription);
    expectApiGet(api);

    loader = TestbedHarnessEnvironment.loader(fixture);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);
    fixture.detectChanges();
  }

  function expectApiSubscriptionGet(subscription: Subscription, expands = 'plan,application,subscribedBy'): void {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscription.id}?expands=${expands}`,
        method: 'GET',
      })
      .flush(subscription);
  }

  function expectApiPlansList(plans: Plan[], securities: string[], mode: PlanMode): void {
    const securitiesParam = securities.length > 0 ? `&securities=${securities}` : '';
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/plans?page=1&perPage=9999${securitiesParam}&statuses=PUBLISHED&mode=${mode}`,
        method: 'GET',
      })
      .flush({ data: plans });
  }

  function expectApiSubscriptionUpdate(subscriptionId: string, updateSubscription: UpdateSubscription, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}`,
      method: 'PUT',
    });
    expect(JSON.stringify(req.request.body)).toEqual(JSON.stringify(updateSubscription));
    req.flush(subscription);
  }

  function expectApiSubscriptionTransfer(subscriptionId: string, planId: string, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/_transfer`,
      method: 'POST',
    });
    expect(req.request.body.planId).toEqual(planId);
    req.flush(subscription);
  }

  function expectApiSubscriptionPause(subscriptionId: string, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/_pause`,
      method: 'POST',
    });
    expect(req.request.body).toEqual({});
    req.flush(subscription);
  }

  function expectApiSubscriptionResume(subscriptionId: string, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/_resume`,
      method: 'POST',
    });
    expect(req.request.body).toEqual({});
    req.flush(subscription);
  }

  function expectApiSubscriptionFailureResume(subscriptionId: string, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/_resumeFailure`,
      method: 'POST',
    });
    expect(req.request.body).toEqual({});
    req.flush(subscription);
  }

  function expectApiSubscriptionClose(subscriptionId: string, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/_close`,
      method: 'POST',
    });
    expect(req.request.body).toEqual({});
    req.flush(subscription);
  }

  function expectApiSubscriptionValidate(subscriptionId: string, acceptSubscription: AcceptSubscription, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/_accept`,
      method: 'POST',
    });
    expect(JSON.stringify(req.request.body)).toEqual(JSON.stringify(acceptSubscription));
    req.flush(subscription);
  }

  function expectApiSubscriptionVerify(isUnique: boolean, key: string): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/_verify`,
      method: 'POST',
    });
    const verifySubscription: VerifySubscription = {
      applicationId: APP_ID,
      apiKey: key,
    };
    expect(req.request.body).toEqual(verifySubscription);
    req.flush({ ok: isUnique });
  }

  function expectApiSubscriptionReject(subscriptionId: string, reason: string, subscription: Subscription): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/_reject`,
      method: 'POST',
    });
    expect(req.request.body).toEqual({ reason });
    req.flush(subscription);
  }

  function expectApiGet(api: GenericApi = fakeApiV4({ id: API_ID })) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`,
        method: 'GET',
      })
      .flush(api);
  }

  function expectApiKeyListGet(
    subscriptionId: string = SUBSCRIPTION_ID,
    apiKeys: ApiKey[] = [fakeApiKey()],
    page = 1,
    perPage = 10,
    totalCount = 1,
  ) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/api-keys?page=${page}&perPage=${perPage}`,
        method: 'GET',
      })
      .flush({ data: apiKeys, pagination: { page, perPage, totalCount } });
  }

  function expectApiKeyRenew(subscriptionId: string, customApiKey: string, apiKey: ApiKey): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${subscriptionId}/api-keys/_renew`,
      method: 'POST',
    });
    expect(req.request.body).toEqual({ customApiKey });
    req.flush(apiKey);
  }

  function expectApiKeyUpdate(subscriptionId: string, expireAt: Date, apiKey: ApiKey): void {
    const req = httpTestingController.expectOne({
      url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/subscriptions/${SUBSCRIPTION_ID}/api-keys/${apiKey.id}`,
      method: 'PUT',
    });
    expect(JSON.stringify(req.request.body)).toEqual(JSON.stringify({ expireAt }));
    req.flush(apiKey);
  }
});
