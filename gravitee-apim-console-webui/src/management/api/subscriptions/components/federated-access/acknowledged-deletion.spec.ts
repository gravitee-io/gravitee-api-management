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
import { HttpErrorResponse } from '@angular/common/http';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { InteractivityChecker } from '@angular/cdk/a11y';
import { MatDialog } from '@angular/material/dialog';
import { MatDialogHarness } from '@angular/material/dialog/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { GioConfirmDialogHarness, GioConfirmDialogModule } from '@gravitee/ui-particles-angular';
import { Observable, of, throwError } from 'rxjs';

import { withAcknowledgement } from './acknowledged-deletion';

import { DeletionOutcome } from '../../../../../entities/management-api-v2';

@Component({ template: '', standalone: true })
class HostComponent {}

describe('withAcknowledgement', () => {
  const refused = new HttpErrorResponse({
    status: 400,
    error: {
      technicalCode: 'subscription.acknowledgementRequired',
      message: 'Access may remain. Access requests: sub-1 <b>(registration reg-1, access request ar-1)</b>',
    },
  });

  let fixture: ComponentFixture<HostComponent>;
  let send: jest.Mock<Observable<DeletionOutcome>, [boolean]>;
  let next: jest.Mock;
  let error: jest.Mock;
  let complete: jest.Mock;

  const run = () => withAcknowledgement(TestBed.inject(MatDialog), send).subscribe({ next, error, complete });
  const loader = () => TestbedHarnessEnvironment.documentRootLoader(fixture);
  const dialogs = () => loader().getAllHarnesses(MatDialogHarness);
  const dialogText = async () => {
    const [dialog] = await dialogs();
    return (await (await dialog.host()).text()).replace(/\s+/g, ' ');
  };
  const buttons = () => loader().getHarness(GioConfirmDialogHarness);

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HostComponent, NoopAnimationsModule, GioConfirmDialogModule] }).overrideProvider(
      InteractivityChecker,
      { useValue: { isFocusable: () => true, isTabbable: () => true } },
    );
    fixture = TestBed.createComponent(HostComponent);
    send = jest.fn();
    next = jest.fn();
    error = jest.fn();
    complete = jest.fn();
  });

  it.each([[null], [{}], [{ accessRequestsToRemove: [], skippedApis: [], failedApis: [] }]])(
    'should ask and show nothing when the answer is %j',
    async outcome => {
      send.mockReturnValue(of(outcome));
      run();
      expect(send.mock.calls).toEqual([[false]]);
      expect(next).toHaveBeenCalledWith(outcome);
      expect(await dialogs()).toHaveLength(0);
    },
  );

  it('should show the refusal as returned and send the acknowledgement once confirmed', async () => {
    send.mockReturnValueOnce(throwError(() => refused)).mockReturnValueOnce(of({}));
    run();

    const text = await dialogText();
    expect(text).toContain('Access may remain. Access requests: sub-1 <b>(registration reg-1, access request ar-1)</b>');
    expect(text).toContain('This list is as of now');
    expect(send).toHaveBeenCalledTimes(1);
    expect(TestBed.inject(MatDialog).openDialogs[0].disableClose).toBeFalsy();

    await (await buttons()).confirm();
    expect(send.mock.calls).toEqual([[false], [true]]);
    expect(next).toHaveBeenCalledTimes(1);
    expect(await dialogs()).toHaveLength(0);
  });

  it('should do nothing more when the acknowledgement is cancelled', async () => {
    send.mockReturnValue(throwError(() => refused));
    run();
    await (await buttons()).cancel();

    expect(send.mock.calls).toEqual([[false]]);
    expect(next).not.toHaveBeenCalled();
    expect(error).not.toHaveBeenCalled();
    expect(complete).toHaveBeenCalled();
  });

  it('should hand over the error of the acknowledged call', async () => {
    const other = new HttpErrorResponse({ status: 400, error: { technicalCode: 'subscription.closeRefusedByProvider', message: 'No' } });
    send.mockReturnValueOnce(throwError(() => refused)).mockReturnValueOnce(throwError(() => other));
    run();
    await (await buttons()).confirm();

    expect(error).toHaveBeenCalledWith(other);
    expect(await dialogs()).toHaveLength(0);
  });

  it('should not ask for an acknowledgement on another error', async () => {
    const other = new HttpErrorResponse({ status: 0 });
    send.mockReturnValue(throwError(() => other));
    run();

    expect(error).toHaveBeenCalledWith(other);
    expect(await dialogs()).toHaveLength(0);
  });

  describe('when the close cannot be confirmed', () => {
    const notConfirmed = new HttpErrorResponse({
      status: 400,
      error: { technicalCode: 'subscription.closeRefusedByProvider', message: 'Still <b>active</b>' },
    });
    let sendInGraviteeOnly: jest.Mock<Observable<DeletionOutcome>, [boolean]>;
    const runWithOption = () =>
      withAcknowledgement(TestBed.inject(MatDialog), send, sendInGraviteeOnly).subscribe({ next, error, complete });

    beforeEach(() => {
      send.mockReturnValue(throwError(() => notConfirmed));
      sendInGraviteeOnly = jest.fn();
    });

    it('should offer to close in Gravitee only, then ask for the acknowledgement and show what remains once', async () => {
      const outcome: DeletionOutcome = { accessRequestsToRemove: [{ subscriptionId: 'sub-1', identityConfirmed: false }] };
      sendInGraviteeOnly.mockReturnValueOnce(throwError(() => refused)).mockReturnValueOnce(of(outcome));
      runWithOption();

      const text = await dialogText();
      expect(text).toContain('Still <b>active</b>');
      expect(text).toContain('Close in Gravitee only');
      expect(sendInGraviteeOnly).not.toHaveBeenCalled();

      await (await buttons()).confirm();
      expect(sendInGraviteeOnly.mock.calls).toEqual([[false]]);
      expect(await dialogText()).toContain('Access may remain. Access requests');

      await (await buttons()).confirm();
      expect(sendInGraviteeOnly.mock.calls).toEqual([[false], [true]]);
      expect(send).toHaveBeenCalledTimes(1);
      expect(await dialogText()).toContain('sub-1 (search Solace for this subscription id)');

      await (await buttons()).confirm();
      expect(next.mock.calls).toEqual([[outcome]]);
      expect(await dialogs()).toHaveLength(0);
    });

    it('should do nothing more when the option is declined', async () => {
      runWithOption();
      await (await buttons()).cancel();

      expect(sendInGraviteeOnly).not.toHaveBeenCalled();
      expect(error).not.toHaveBeenCalled();
      expect(complete).toHaveBeenCalled();
    });

    it('should hand over the error when the option is not given', async () => {
      run();
      expect(error).toHaveBeenCalledWith(notConfirmed);
      expect(await dialogs()).toHaveLength(0);
    });

    it('should not offer the option on another error', async () => {
      const other = new HttpErrorResponse({ status: 400, error: { message: 'No' } });
      send.mockReturnValue(throwError(() => other));
      runWithOption();
      expect(error).toHaveBeenCalledWith(other);
      expect(await dialogs()).toHaveLength(0);
    });
  });

  it('should show what remains until it is dismissed', async () => {
    const outcome: DeletionOutcome = {
      deletionWarning: { message: 'The <i>username</i> may be deleted.', computed: true, messageVpns: ['vpn-1', 'vpn-2'] },
      accessRequestsToRemove: [
        { subscriptionId: 'sub-1', registrationId: 'reg-1', accessRequestId: 'ar-1', identityConfirmed: true },
        { subscriptionId: 'sub-2', registrationId: 'reg-2', accessRequestId: 'ar-2', identityConfirmed: false },
      ],
    };
    send.mockReturnValue(of(outcome));
    run();

    const text = await dialogText();
    expect(text).toContain('The <i>username</i> may be deleted.');
    expect(text).toContain('Message VPNs: vpn-1, vpn-2');
    expect(text).toContain('sub-1 (registration reg-1, access request ar-1)');
    expect(text).toContain('sub-2 (search Solace for this subscription id)');
    expect(text).not.toContain('ar-2');
    expect(text).not.toContain('Not deleted');
    expect(text).not.toContain('Failed');
    expect(text).not.toContain('Cancel');
    expect(TestBed.inject(MatDialog).openDialogs[0].disableClose).toBe(true);
    expect(next).not.toHaveBeenCalled();

    await (await buttons()).confirm();
    expect(next).toHaveBeenCalledWith(outcome);
  });

  it.each([
    [{ computed: false, messageVpns: [] }, 'Message VPNs: could not be computed'],
    [{ computed: true, messageVpns: [] }, 'Message VPNs: none known'],
  ])('should say that no Message VPN is given: %j', async (warning, expected) => {
    send.mockReturnValue(of({ deletionWarning: { message: 'Warning', ...warning } }));
    run();
    expect(await dialogText()).toContain(expected);
  });

  it('should list the APIs that were skipped or failed', async () => {
    send.mockReturnValue(
      of({
        skippedApis: [{ id: 'api-1', name: 'Published <one>' }],
        failedApis: [
          { id: 'api-2', name: 'Broken', reason: 'Solace <refused>' },
          { id: 'api-3', name: 'Silent' },
        ],
      }),
    );
    run();

    const text = await dialogText();
    expect(text).toContain('Not deleted, because they are published: Published <one>');
    expect(text).toContain('Broken: Solace <refused>');
    expect(text).toContain('Silent: reason not given');
    expect(text).not.toContain('Message VPNs');
    expect(text).not.toContain('Access requests to remove');
  });
});
