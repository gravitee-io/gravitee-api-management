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
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { provideNoopAnimations } from '@angular/platform-browser/animations';

import { SubmitCsrDialogComponent, SubmitCsrDialogData } from './submit-csr-dialog.component';
import { SubmitCsrDialogHarness } from './submit-csr-dialog.component.harness';
import { ConfigService } from '../../../../../../services/config.service';
import { AppTestingModule, TESTING_BASE_URL } from '../../../../../../testing/app-testing.module';

const APPLICATION_ID = 'app-1';
const CSR_URL = `${TESTING_BASE_URL}/applications/${APPLICATION_ID}/certificate-request`;
const PEM_CSR = '-----BEGIN CERTIFICATE REQUEST-----\nMIIBfake\n-----END CERTIFICATE REQUEST-----\n';
const DER_BYTES = new Uint8Array([0x30, 0x82, 0x01, 0x0a, 0xff, 0x00]);
const readAsArrayBuffer = FileReader.prototype.readAsArrayBuffer;

describe('SubmitCsrDialogComponent', () => {
  let fixture: ComponentFixture<SubmitCsrDialogComponent>;
  let harness: SubmitCsrDialogHarness;
  let httpTestingController: HttpTestingController;
  let dialogRef: { close: jest.Mock; disableClose?: boolean };

  async function init(data: SubmitCsrDialogData = { applicationId: APPLICATION_ID }): Promise<void> {
    dialogRef = { close: jest.fn() };

    await TestBed.configureTestingModule({
      imports: [SubmitCsrDialogComponent, AppTestingModule],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideNoopAnimations(),
        { provide: ConfigService, useValue: { baseURL: TESTING_BASE_URL } },
        { provide: MAT_DIALOG_DATA, useValue: data },
        { provide: MatDialogRef, useValue: dialogRef },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(SubmitCsrDialogComponent);
    harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, SubmitCsrDialogHarness);
    httpTestingController = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    await fixture.whenStable();
  }

  /** Selects a file through the file input, as the browser does, and waits for it to be read. */
  async function selectCsrFile(file: File): Promise<void> {
    const fileRead = waitForNextFileRead();
    const input: HTMLInputElement = fixture.nativeElement.querySelector('[data-testid="csr-file-input"]');
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    input.dispatchEvent(new Event('change'));
    await fileRead;
    fixture.detectChanges();
  }

  /** Resolves one task after the next file read ends, once the component's handling of the read content has settled. */
  function waitForNextFileRead(): Promise<void> {
    return new Promise(resolve => {
      jest.spyOn(FileReader.prototype, 'readAsArrayBuffer').mockImplementationOnce(function (this: FileReader, blob: Blob) {
        this.addEventListener('loadend', () => setTimeout(resolve, 0));
        readAsArrayBuffer.call(this, blob);
      });
    });
  }

  function chooseCsrFile(file: File): void {
    const input: HTMLInputElement = fixture.nativeElement.querySelector('[data-testid="csr-file-input"]');
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    // jsdom keeps a file input's value empty; a writable value shows whether the dialog resets it.
    Object.defineProperty(input, 'value', { value: `C:\\fakepath\\${file.name}`, writable: true, configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  interface HeldFileRead {
    finish(): Promise<void>;
    fail(): Promise<void>;
  }

  /** Holds the next file reads until the test finishes or fails each one, in the order it chooses. */
  function holdFileReads(): HeldFileRead[] {
    const held: HeldFileRead[] = [];
    jest.spyOn(FileReader.prototype, 'readAsArrayBuffer').mockImplementation(function (this: FileReader, blob: Blob) {
      held.push(holdFileRead(this, blob));
    });
    return held;
  }

  function holdFileRead(reader: FileReader, blob: Blob): HeldFileRead {
    return {
      finish: () =>
        new Promise<void>(resolve => {
          reader.addEventListener('loadend', () => setTimeout(resolve, 0));
          readAsArrayBuffer.call(reader, blob);
        }).then(() => fixture.detectChanges()),
      fail: () =>
        new Promise<void>(resolve => {
          reader.onerror?.(new ProgressEvent('error') as ProgressEvent<FileReader>);
          setTimeout(resolve, 0);
        }).then(() => fixture.detectChanges()),
    };
  }

  function expectSubmitted(csr: string): void {
    const req = httpTestingController.expectOne(CSR_URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ csr });
    req.flush({ id: 'csr-1', csr: PEM_CSR, status: 'PENDING' }, { status: 201, statusText: 'Created' });
    fixture.detectChanges();
  }

  function flushSubmitWithError(error: { code?: string; message: string }, status = 400): void {
    httpTestingController
      .expectOne(CSR_URL)
      .flush({ errors: [{ ...error, status: String(status) }] }, { status, statusText: status === 400 ? 'Bad Request' : 'Error' });
    fixture.detectChanges();
  }

  afterEach(() => {
    FileReader.prototype.readAsArrayBuffer = readAsArrayBuffer;
    httpTestingController.verify();
  });

  beforeEach(async () => {
    await init();
  });

  it('should offer to upload or paste a CSR, without any date field', async () => {
    expect(fixture.nativeElement.querySelector('[data-testid="csr-file-input"]').getAttribute('accept')).toBe('.csr,.req,.pem');
    expect(await harness.csrInput()).toBeTruthy();
    expect(fixture.nativeElement.querySelector('input[matDatepicker], mat-datepicker')).toBeNull();
  });

  it('should not submit until a request is given', async () => {
    expect(await harness.isSubmitDisabled()).toBe(true);
  });

  it('should submit a pasted PEM request and close the dialog', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    await harness.clickSubmit();

    expectSubmitted(PEM_CSR.trim());
    expect(dialogRef.close).toHaveBeenCalledWith(true);
  });

  it('should put an uploaded PEM file in the text field and send it as text', async () => {
    await selectCsrFile(new File([PEM_CSR], 'payments.csr'));

    expect(await (await harness.csrInput())!.getValue()).toBe(PEM_CSR);
    await harness.clickSubmit();

    expectSubmitted(PEM_CSR.trim());
  });

  it('should send a binary .req file as base64', async () => {
    await selectCsrFile(new File([DER_BYTES], 'payments.req'));

    expect(fixture.nativeElement.querySelector('[data-testid="csr-der-file"]').textContent).toContain('payments.req');
    expect(await harness.csrInput()).toBeNull();
    await harness.clickSubmit();

    expectSubmitted(btoa(String.fromCharCode(...DER_BYTES)));
  });

  it('should read a PEM file saved with a byte order mark as PEM', async () => {
    await selectCsrFile(new File([new Uint8Array([0xef, 0xbb, 0xbf]), PEM_CSR], 'payments.pem'));
    await harness.clickSubmit();

    expectSubmitted(PEM_CSR.trim());
  });

  it('should go back to the text field when the binary file is removed', async () => {
    await selectCsrFile(new File([DER_BYTES], 'payments.req'));
    fixture.nativeElement.querySelector('[data-testid="csr-remove-file"]').click();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="csr-der-file"]')).toBeNull();
    expect(await harness.csrInput()).toBeTruthy();
    expect(await harness.isSubmitDisabled()).toBe(true);
  });

  it('should send the PEM file chosen after a binary one, not the binary one', async () => {
    await selectCsrFile(new File([DER_BYTES], 'payments.req'));
    await selectCsrFile(new File([PEM_CSR], 'payments.csr'));
    await harness.clickSubmit();

    expectSubmitted(PEM_CSR.trim());
  });

  it('should refuse a pasted request that is not PEM', async () => {
    await (await harness.csrInput())!.setValue('MIIBfakebase64');

    expect(fixture.componentInstance.csrControl.hasError('notPem')).toBe(true);
    expect(await harness.isSubmitDisabled()).toBe(true);
  });

  it('should refuse a request longer than 16384 characters without calling the API', async () => {
    await selectCsrFile(new File([new Uint8Array(12_289).fill(0x30)], 'huge.req'));
    await harness.clickSubmit();

    httpTestingController.expectNone(CSR_URL);
    expect(await harness.csrErrorText()).toContain('too long');
    expect(dialogRef.close).not.toHaveBeenCalled();
  });

  it('should send a request of exactly 16384 characters', async () => {
    await selectCsrFile(new File([new Uint8Array(12_288).fill(0x30)], 'largest.req'));
    await harness.clickSubmit();

    const req = httpTestingController.expectOne(CSR_URL);
    expect(req.request.body.csr).toHaveLength(16_384);
    req.flush({ id: 'csr-1', csr: PEM_CSR, status: 'PENDING' });
  });

  it('should show the invalid request error and keep the dialog open when the server refuses the CSR', async () => {
    await selectCsrFile(new File(['just some text'], 'notes.req'));
    await harness.clickSubmit();

    flushSubmitWithError({ code: 'errors.clientCertificateRequest.invalid', message: 'Refused by the server' });

    expect(await harness.csrErrorText()).toContain('This is not a valid certificate request');
    expect(await harness.submitErrorText()).toBeNull();
    expect(dialogRef.close).not.toHaveBeenCalled();
  });

  it('should show the too long error when the server refuses the CSR for its length', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    await harness.clickSubmit();

    flushSubmitWithError({ code: 'errors.clientCertificateRequest.tooLong', message: 'Too long' });

    expect(await harness.csrErrorText()).toContain('too long');
  });

  it('should show the general error when the submission fails for another reason', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    await harness.clickSubmit();

    flushSubmitWithError({ message: 'CSR upload is disabled' }, 403);

    expect(await harness.csrErrorText()).toBeNull();
    expect(await harness.submitErrorText()).toContain('could not be sent');
    expect(dialogRef.close).not.toHaveBeenCalled();
  });

  it('should clear a previous error when the request is sent again', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    await harness.clickSubmit();
    flushSubmitWithError({ code: 'errors.clientCertificateRequest.invalid', message: 'Refused' });

    await harness.clickSubmit();

    expect(await harness.csrErrorText()).toBeNull();
    expectSubmitted(PEM_CSR.trim());
  });

  it('should clear the error when another file is chosen', async () => {
    await selectCsrFile(new File(['just some text'], 'notes.req'));
    await harness.clickSubmit();
    flushSubmitWithError({ code: 'errors.clientCertificateRequest.invalid', message: 'Refused' });

    await selectCsrFile(new File([PEM_CSR], 'payments.csr'));

    expect(await harness.csrErrorText()).toBeNull();
  });

  it('should show an error when the chosen file cannot be read', async () => {
    const reads = holdFileReads();
    chooseCsrFile(new File([PEM_CSR], 'payments.csr'));
    await reads[0].fail();

    expect(await harness.csrErrorText()).toContain('This file could not be read');
    expect(fixture.nativeElement.querySelector('[data-testid="csr-file-input"]').value).toBe('');
    expect(await harness.isSubmitDisabled()).toBe(true);
  });

  it('should drop a pasted request when the file chosen to replace it cannot be read', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    const reads = holdFileReads();
    chooseCsrFile(new File([PEM_CSR], 'payments.csr'));
    await reads[0].fail();

    expect(await (await harness.csrInput())!.getValue()).toBe('');
    expect(await harness.isSubmitDisabled()).toBe(true);
    await harness.clickSubmit();
    httpTestingController.expectNone(CSR_URL);
  });

  it('should not allow submitting while a file is being read', async () => {
    const textarea = (await harness.csrInput())!;
    await textarea.setValue(PEM_CSR);
    const reads = holdFileReads();
    chooseCsrFile(new File([DER_BYTES], 'payments.req'));

    expect(await harness.isSubmitDisabled()).toBe(true);

    await reads[0].finish();
    expect(await harness.isSubmitDisabled()).toBe(false);
  });

  it('should keep the latest file when an earlier read ends after it', async () => {
    const reads = holdFileReads();
    chooseCsrFile(new File([DER_BYTES], 'first.req'));
    chooseCsrFile(new File([PEM_CSR], 'second.csr'));
    await reads[1].finish();
    await reads[0].finish();
    await harness.clickSubmit();

    expectSubmitted(PEM_CSR.trim());
    expect(fixture.nativeElement.querySelector('[data-testid="csr-der-file"]')).toBeNull();
  });

  it('should ignore a failed read of a file that was replaced', async () => {
    const reads = holdFileReads();
    chooseCsrFile(new File([DER_BYTES], 'first.req'));
    chooseCsrFile(new File([PEM_CSR], 'second.csr'));
    await reads[1].finish();
    await reads[0].fail();

    expect(await harness.csrErrorText()).toBeNull();
    await harness.clickSubmit();
    expectSubmitted(PEM_CSR.trim());
  });

  it('should stay empty when the binary file is removed while another file is being read', async () => {
    await selectCsrFile(new File([DER_BYTES], 'first.req'));
    const reads = holdFileReads();
    chooseCsrFile(new File([PEM_CSR], 'second.csr'));
    fixture.nativeElement.querySelector('[data-testid="csr-remove-file"]').click();
    fixture.detectChanges();
    await reads[0].finish();

    expect(fixture.nativeElement.querySelector('[data-testid="csr-der-file"]')).toBeNull();
    expect(await (await harness.csrInput())!.getValue()).toBe('');
    expect(await harness.isSubmitDisabled()).toBe(true);
  });

  it('should not allow submitting again while the request is being sent', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    await harness.clickSubmit();

    expect(await harness.isSubmitDisabled()).toBe(true);

    expectSubmitted(PEM_CSR.trim());
  });

  it('should not let the dialog be closed while the request is being sent', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    await harness.clickSubmit();

    expect(await harness.isCancelDisabled()).toBe(true);
    expect(dialogRef.disableClose).toBe(true);

    expectSubmitted(PEM_CSR.trim());
    expect(dialogRef.close).toHaveBeenCalledWith(true);
  });

  it('should let the dialog be closed again when the request fails', async () => {
    await (await harness.csrInput())!.setValue(PEM_CSR);
    await harness.clickSubmit();
    flushSubmitWithError({ message: 'Internal error' }, 500);

    expect(await harness.isCancelDisabled()).toBe(false);
    expect(dialogRef.disableClose).toBe(false);
    await harness.clickCancel();
    expect(dialogRef.close).toHaveBeenCalledWith(undefined);
  });

  it('should close without a result on cancel', async () => {
    await harness.clickCancel();

    expect(dialogRef.close).toHaveBeenCalledWith(undefined);
    httpTestingController.expectNone(CSR_URL);
  });
});
