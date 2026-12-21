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
import { InteractivityChecker } from '@angular/cdk/a11y';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';

import { ApplicationTabSettingsCertificatesComponent } from './application-tab-settings-certificates.component';
import { ApplicationTabSettingsCertificatesHarness } from './application-tab-settings-certificates.harness';
import { SubmitCsrDialogHarness } from './submit-csr-dialog/submit-csr-dialog.component.harness';
import { ConfirmDialogHarness } from '../../../../../components/confirm-dialog/confirm-dialog.harness';
import { ClientCertificate, ClientCertificateRequest } from '../../../../../entities/application/client-certificate';
import { Configuration } from '../../../../../entities/configuration/configuration';
import { fakeUserApplicationPermissions } from '../../../../../entities/permission/permission.fixtures';
import { ConfigService } from '../../../../../services/config.service';
import { AppTestingModule, TESTING_BASE_URL } from '../../../../../testing/app-testing.module';

const fakeCertificate = (overrides: Partial<ClientCertificate> = {}): ClientCertificate => ({
  id: 'cert-1',
  name: 'My Certificate',
  status: 'ACTIVE',
  createdAt: '2026-01-01T00:00:00Z',
  ...overrides,
});

describe('ApplicationTabSettingsCertificatesComponent', () => {
  let fixture: ComponentFixture<ApplicationTabSettingsCertificatesComponent>;
  let httpTestingController: HttpTestingController;
  let rootLoader: HarnessLoader;
  const applicationId = 'app-1';
  let configService: { baseURL: string; configuration: Configuration };

  beforeEach(async () => {
    configService = { baseURL: TESTING_BASE_URL, configuration: {} };
    await TestBed.configureTestingModule({
      imports: [ApplicationTabSettingsCertificatesComponent, AppTestingModule],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideNoopAnimations(),
        provideRouter([]),
        { provide: ConfigService, useValue: configService },
      ],
    })
      .overrideProvider(InteractivityChecker, {
        useValue: {
          isFocusable: () => true,
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(ApplicationTabSettingsCertificatesComponent);
    httpTestingController = TestBed.inject(HttpTestingController);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);
    fixture.componentRef.setInput('applicationId', applicationId);
    fixture.componentRef.setInput('userApplicationPermissions', fakeUserApplicationPermissions({ DEFINITION: ['U'] }));
  });

  afterEach(() => httpTestingController.verify());

  /** `certificateRequest` answers the CSR read, made only when CSR upload is enabled; null answers 404. */
  async function initWithCertificates(
    data: ClientCertificate[] = [],
    totalElements = data.length,
    certificateRequest: ClientCertificateRequest | null = null,
  ): Promise<ApplicationTabSettingsCertificatesHarness> {
    fixture.detectChanges();
    httpTestingController
      .match(req => req.url.includes(`/applications/${applicationId}/certificates`))
      .forEach(req =>
        req.flush({
          data,
          metadata: { paginateMetaData: { totalElements } },
        }),
      );
    flushCertificateRequest(certificateRequest);
    fixture.detectChanges();
    await fixture.whenStable();
    return TestbedHarnessEnvironment.harnessForFixture(fixture, ApplicationTabSettingsCertificatesHarness);
  }

  describe('download of the latest certificate', () => {
    const latest = {
      id: 'cert-2',
      name: 'My Production Cert',
      certificate: '-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----',
    };

    function readBlobAsText(blob: Blob): Promise<string> {
      return new Promise(resolve => {
        const reader = new FileReader();
        reader.onload = () => resolve(reader.result as string);
        reader.readAsText(blob);
      });
    }

    const originalCreateObjectURL = URL.createObjectURL;
    const originalRevokeObjectURL = URL.revokeObjectURL;

    afterEach(() => {
      Object.assign(URL, { createObjectURL: originalCreateObjectURL, revokeObjectURL: originalRevokeObjectURL });
      jest.restoreAllMocks();
    });

    function enableDownload(enabled: boolean): void {
      configService.configuration = { portalNext: { certificateDownload: { enabled } } };
    }

    it('should hide the download button when certificate download is disabled', async () => {
      enableDownload(false);
      const harness = await initWithCertificates([fakeCertificate()]);
      expect(await harness.getDownloadButton()).toBeNull();
    });

    it('should hide the download button when the setting is not defined', async () => {
      const harness = await initWithCertificates([fakeCertificate()]);
      expect(await harness.getDownloadButton()).toBeNull();
    });

    it('should hide the download button when the application has no certificate', async () => {
      enableDownload(true);
      const harness = await initWithCertificates([]);
      expect(await harness.getDownloadButton()).toBeNull();
    });

    it('should show the download button on a page that lists only revoked certificates', async () => {
      enableDownload(true);
      const harness = await initWithCertificates([fakeCertificate({ status: 'REVOKED' })], 11);
      expect(await harness.getDownloadButton()).toBeTruthy();
    });

    it('should show the download button to a reader when download is enabled', async () => {
      enableDownload(true);
      fixture.componentRef.setInput('userApplicationPermissions', fakeUserApplicationPermissions({ DEFINITION: ['R'] }));
      const harness = await initWithCertificates([fakeCertificate({ status: 'SCHEDULED' })]);
      expect(await harness.getDownloadButton()).toBeTruthy();
      expect(await harness.getUploadButton()).toBeNull();
    });

    it('should save the latest certificate as a .pem file', async () => {
      enableDownload(true);
      const createObjectURL = jest.fn().mockReturnValue('blob:latest');
      const revokeObjectURL = jest.fn();
      Object.assign(URL, { createObjectURL, revokeObjectURL });
      let attachedWhenClicked = false;
      const clickSpy = jest.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
        attachedWhenClicked = document.body.contains(this);
      });

      const harness = await initWithCertificates([fakeCertificate()]);
      await harness.clickDownloadButton();
      const req = httpTestingController.expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificates/_latest`);
      expect(req.request.method).toEqual('GET');
      req.flush(latest);

      expect(clickSpy).toHaveBeenCalledTimes(1);
      const savedLink = clickSpy.mock.contexts[0] as HTMLAnchorElement;
      expect(savedLink.download).toEqual('my-production-cert.pem');
      expect(savedLink.href).toEqual('blob:latest');
      const blob: Blob = createObjectURL.mock.calls[0][0];
      expect(blob.type).toEqual('application/x-pem-file');
      expect(await readBlobAsText(blob)).toEqual(latest.certificate);
      expect(attachedWhenClicked).toBe(true);
      expect(document.body.contains(savedLink)).toBe(false);
    });

    it('should revoke the object URL only after the click has been handled', async () => {
      enableDownload(true);
      const revokeObjectURL = jest.fn();
      Object.assign(URL, { createObjectURL: jest.fn().mockReturnValue('blob:latest'), revokeObjectURL });
      jest.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);

      const harness = await initWithCertificates([fakeCertificate()]);
      await harness.clickDownloadButton();
      httpTestingController.expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificates/_latest`).flush(latest);

      expect(revokeObjectURL).not.toHaveBeenCalled();
      await new Promise(resolve => setTimeout(resolve));
      expect(revokeObjectURL).toHaveBeenCalledWith('blob:latest');
    });

    it('should say certificate download is disabled when the download is refused', async () => {
      enableDownload(true);
      const harness = await initWithCertificates([fakeCertificate()]);
      await harness.clickDownloadButton();
      httpTestingController
        .expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificates/_latest`)
        .flush({ message: 'Certificate download is not enabled on this environment.' }, { status: 403, statusText: 'Forbidden' });
      fixture.detectChanges();

      const error = await harness.getErrorMessage();
      expect(await error?.text()).toContain('Certificate download is not enabled on this portal.');
    });

    it('should show a generic error when the download fails', async () => {
      enableDownload(true);
      const harness = await initWithCertificates([fakeCertificate()]);
      await harness.clickDownloadButton();
      httpTestingController
        .expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificates/_latest`)
        .flush({ message: 'Internal error' }, { status: 500, statusText: 'Internal Server Error' });
      fixture.detectChanges();

      const error = await harness.getErrorMessage();
      expect(await error?.text()).toContain('An error occurred while downloading the certificate');
    });

    it('should say there is no certificate to download when every certificate is revoked', async () => {
      enableDownload(true);
      const harness = await initWithCertificates([fakeCertificate({ status: 'REVOKED' })]);
      await harness.clickDownloadButton();
      httpTestingController
        .expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificates/_latest`)
        .flush({ message: 'The application has no certificate that is not revoked.' }, { status: 404, statusText: 'Not Found' });
      fixture.detectChanges();

      const error = await harness.getErrorMessage();
      expect(await error?.text()).toContain('This application has no certificate to download.');
    });
  });

  it('should show empty state when no certificates', async () => {
    const harness = await initWithCertificates([]);
    expect(await harness.getEmptyState()).toBeTruthy();
    expect(await harness.getPaginatedTable()).toBeNull();
  });

  it('should show paginated table when certificates exist', async () => {
    const harness = await initWithCertificates([fakeCertificate()]);
    expect(await harness.getEmptyState()).toBeNull();
    expect(await harness.getPaginatedTable()).toBeTruthy();
  });

  it('should set totalElements from metadata', async () => {
    await initWithCertificates([fakeCertificate()], 42);
    expect(fixture.componentInstance.totalElements()).toBe(42);
  });

  it('should show error message when loading fails', async () => {
    fixture.detectChanges();
    httpTestingController
      .match(req => req.url.includes(`/applications/${applicationId}/certificates`))
      .forEach(req => req.flush({ error: 'Server error' }, { status: 500, statusText: 'Internal Server Error' }));
    fixture.detectChanges();
    await fixture.whenStable();

    const harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, ApplicationTabSettingsCertificatesHarness);
    expect(await harness.getErrorMessage()).toBeTruthy();
  });

  it('should filter active tab correctly', async () => {
    const certs = [
      fakeCertificate({ id: 'c1', status: 'ACTIVE' }),
      fakeCertificate({ id: 'c2', status: 'ACTIVE_WITH_END' }),
      fakeCertificate({ id: 'c3', status: 'REVOKED' }),
    ];
    await initWithCertificates(certs);

    expect(fixture.componentInstance.activeCertificates()).toHaveLength(2);
    expect(fixture.componentInstance.activeCertificates().map(c => c.id)).toEqual(['c1', 'c2']);
  });

  it('should filter history tab correctly', async () => {
    const certs = [fakeCertificate({ id: 'c1', status: 'ACTIVE' }), fakeCertificate({ id: 'c2', status: 'REVOKED' })];
    await initWithCertificates(certs);

    expect(fixture.componentInstance.historyCertificates()).toHaveLength(1);
    expect(fixture.componentInstance.historyCertificates()[0].id).toBe('c2');
  });

  it('should format expired cert as "Expired"', () => {
    const past = new Date(Date.now() - 86400000).toISOString();
    expect(fixture.componentInstance.formatDaysRemaining(past)).toBe('Expired');
  });

  it('should format no-expiry cert as "—"', () => {
    expect(fixture.componentInstance.formatDaysRemaining(undefined)).toBe('—');
  });

  it('should format future expiry as days remaining', () => {
    const future = new Date(Date.now() + 2 * 86400000).toISOString();
    const result = fixture.componentInstance.formatDaysRemaining(future);
    expect(Number(result)).toBeGreaterThan(0);
  });

  it('should reload certificates on page change', async () => {
    await initWithCertificates([fakeCertificate()]);

    fixture.componentInstance.onPageChange(2);

    httpTestingController
      .match(req => req.url.includes(`/applications/${applicationId}/certificates`) && req.url.includes('page=2'))
      .forEach(req => req.flush({ data: [], metadata: { paginateMetaData: { totalElements: 0 } } }));

    expect(fixture.componentInstance.currentPage()).toBe(2);
  });

  it('should show upload button when user has UPDATE permission', async () => {
    const harness = await initWithCertificates([fakeCertificate()]);
    expect(await harness.getUploadButton()).toBeTruthy();
  });

  it('should not show upload button when user lacks UPDATE permission', async () => {
    fixture.componentRef.setInput('userApplicationPermissions', fakeUserApplicationPermissions({ DEFINITION: ['R'] }));
    const harness = await initWithCertificates([fakeCertificate()]);
    expect(await harness.getUploadButton()).toBeNull();
  });

  it('should open upload dialog when upload button is clicked', async () => {
    const harness = await initWithCertificates([fakeCertificate()]);
    const dialog = TestBed.inject(MatDialog);
    const openSpy = jest
      .spyOn(dialog, 'open')
      .mockReturnValue({ afterClosed: () => ({ pipe: () => ({ subscribe: () => ({}) }) }) } as never);

    await harness.clickUploadButton();

    expect(openSpy).toHaveBeenCalled();
  });

  describe('Certificate signing request', () => {
    const PEM_CSR = '-----BEGIN CERTIFICATE REQUEST-----\nMIIBfake\n-----END CERTIFICATE REQUEST-----';
    const PENDING_REQUEST: ClientCertificateRequest = {
      id: 'csr-1',
      csr: PEM_CSR,
      status: 'PENDING',
      subject: 'CN=payments.example.test,O=Example,C=CH',
      createdAt: '2026-12-08T12:57:40Z',
    };

    function getRowTexts(): string[] {
      return Array.from(fixture.nativeElement.querySelectorAll('tr.paginated-table__row') as NodeListOf<HTMLElement>).map(row =>
        row.textContent!.replace(/\s+/g, ' ').trim(),
      );
    }

    function getPendingRequestText(): string | null {
      const pendingRequest: HTMLElement | null = fixture.nativeElement.querySelector('[data-testid="certificate-request"]');
      return pendingRequest ? pendingRequest.textContent!.replace(/\s+/g, ' ').trim() : null;
    }

    function setCsrUploadEnabled(enabled: boolean): void {
      configService.configuration = { portalNext: { csrUpload: { enabled } } };
    }

    function getSubmitCsrButton(): HTMLButtonElement | null {
      return fixture.nativeElement.querySelector('[data-testid="submit-csr-button"]');
    }

    it('should offer a CSR next to the certificate upload when CSR upload is enabled', async () => {
      setCsrUploadEnabled(true);
      const harness = await initWithCertificates([fakeCertificate()]);

      expect(getSubmitCsrButton()).toBeTruthy();
      expect(await harness.getUploadButton()).toBeTruthy();
    });

    it('should offer a CSR on an application without any certificate', async () => {
      setCsrUploadEnabled(true);
      await initWithCertificates([]);

      expect(getSubmitCsrButton()).toBeTruthy();
    });

    it('should not offer a CSR when CSR upload is disabled', async () => {
      setCsrUploadEnabled(false);
      const harness = await initWithCertificates([fakeCertificate()]);

      expect(getSubmitCsrButton()).toBeNull();
      expect(await harness.getUploadButton()).toBeTruthy();
    });

    it('should not offer a CSR on an application managed by Kubernetes', async () => {
      setCsrUploadEnabled(true);
      fixture.componentRef.setInput('isManagedByKubernetes', true);
      const harness = await initWithCertificates([fakeCertificate()]);

      expect(getSubmitCsrButton()).toBeNull();
      expect(await harness.getUploadButton()).toBeTruthy();
    });

    it('should not offer a CSR without UPDATE permission', async () => {
      setCsrUploadEnabled(true);
      fixture.componentRef.setInput('userApplicationPermissions', fakeUserApplicationPermissions({ DEFINITION: ['R'] }));
      await initWithCertificates([fakeCertificate()]);

      expect(getSubmitCsrButton()).toBeNull();
    });

    it('should confirm the request was sent and leave the current certificate as it is', async () => {
      setCsrUploadEnabled(true);
      const certificate = fakeCertificate();
      await initWithCertificates([certificate]);

      getSubmitCsrButton()!.click();
      fixture.detectChanges();
      const dialog = await rootLoader.getHarness(SubmitCsrDialogHarness);
      await (await dialog.csrInput())!.setValue(PEM_CSR);
      await dialog.clickSubmit();

      const req = httpTestingController.expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificate-request`);
      expect(req.request.body).toEqual({ csr: PEM_CSR });
      req.flush({ id: 'csr-1', csr: PEM_CSR, status: 'PENDING' }, { status: 201, statusText: 'Created' });
      fixture.detectChanges();
      await fixture.whenStable();
      flushCertificateRequest(PENDING_REQUEST);
      fixture.detectChanges();

      expect(await rootLoader.getHarnessOrNull(SubmitCsrDialogHarness)).toBeNull();
      expect(fixture.nativeElement.querySelector('[role="status"] [data-testid="csr-submitted-message"]').textContent).toContain(
        'Certificate signing request sent',
      );
      expect(fixture.componentInstance.activeCertificates()).toEqual([certificate]);
      httpTestingController.expectNone(req => req.url.includes('/certificates'));
      expect(getPendingRequestText()).toContain('Pending');
      expect(getRowTexts()).toHaveLength(1);
      expect(getRowTexts()[0]).toContain('My Certificate');
    });

    it('should show a pending request above the active certificates, outside their table', async () => {
      setCsrUploadEnabled(true);
      await initWithCertificates([fakeCertificate()], 1, PENDING_REQUEST);

      expect(getPendingRequestText()).toContain('CN=payments.example.test,O=Example,C=CH');
      expect(getPendingRequestText()).toContain('Submitted 2026-12-08');
      expect(fixture.nativeElement.querySelector('[data-testid="certificate-request-status"]').textContent).toContain('Pending');
      const rows = getRowTexts();
      expect(rows).toHaveLength(1);
      expect(rows[0]).toContain('My Certificate');
      expect(fixture.nativeElement.querySelector('.certificates__tab-count').textContent.trim()).toBe('2');
    });

    it('should show the pending request instead of the empty state on an application without certificates', async () => {
      setCsrUploadEnabled(true);
      const harness = await initWithCertificates([], 0, PENDING_REQUEST);

      expect(await harness.getEmptyState()).toBeNull();
      expect(getPendingRequestText()).toContain('Pending');
      expect(getRowTexts()).toHaveLength(0);
      const activeTab: HTMLElement = fixture.nativeElement.querySelector('.mat-mdc-tab-body-active');
      expect(activeTab.querySelector('app-paginated-table')).toBeNull();
    });

    it('should name a request whose subject cannot be read', async () => {
      setCsrUploadEnabled(true);
      await initWithCertificates([], 0, { ...PENDING_REQUEST, subject: undefined });

      expect(getPendingRequestText()).toContain('Certificate signing request');
    });

    it('should name a request whose subject is empty', async () => {
      setCsrUploadEnabled(true);
      await initWithCertificates([], 0, { ...PENDING_REQUEST, subject: '' });

      expect(getPendingRequestText()).toContain('Certificate signing request');
    });

    it('should keep the pages of active certificates to the page size when a request is pending', async () => {
      setCsrUploadEnabled(true);
      const certificates = Array.from({ length: 10 }, (_, index) => fakeCertificate({ id: `cert-${index}`, name: `Certificate ${index}` }));
      await initWithCertificates(certificates, 12, PENDING_REQUEST);
      expect(getRowTexts()).toHaveLength(10);
      expect(getRowTexts()[0]).toContain('Certificate 0');
      expect(getPendingRequestText()).toContain('Pending');

      fixture.componentInstance.onPageChange(2);
      httpTestingController
        .match(req => req.url.includes(`/applications/${applicationId}/certificates`) && req.url.includes('page=2'))
        .forEach(req =>
          req.flush({
            data: [fakeCertificate({ id: 'cert-10', name: 'Certificate 10' }), fakeCertificate({ id: 'cert-11', name: 'Certificate 11' })],
            metadata: { paginateMetaData: { totalElements: 12 } },
          }),
        );
      fixture.detectChanges();

      expect(getRowTexts()).toHaveLength(2);
      expect(getRowTexts()[0]).toContain('Certificate 10');
      expect(getPendingRequestText()).toContain('Pending');
    });

    it('should not show an issued request', async () => {
      setCsrUploadEnabled(true);
      const harness = await initWithCertificates([], 0, { ...PENDING_REQUEST, status: 'ISSUED' });

      expect(await harness.getEmptyState()).toBeTruthy();
      expect(fixture.nativeElement.querySelector('[data-testid="certificate-request-status"]')).toBeNull();
    });

    it('should not read the request when CSR upload is disabled', async () => {
      setCsrUploadEnabled(false);
      await initWithCertificates([fakeCertificate()]);

      httpTestingController.expectNone(req => req.url.endsWith('/certificate-request'));
      expect(fixture.nativeElement.querySelector('[data-testid="certificate-request-status"]')).toBeNull();
    });

    it('should keep the certificates when the request cannot be read', async () => {
      const consoleErrorSpy = jest.spyOn(console, 'error').mockImplementation();
      setCsrUploadEnabled(true);
      fixture.detectChanges();
      httpTestingController
        .match(req => req.url.includes(`/applications/${applicationId}/certificates`))
        .forEach(req => req.flush({ data: [fakeCertificate()], metadata: { paginateMetaData: { totalElements: 1 } } }));
      httpTestingController
        .expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificate-request`)
        .flush({}, { status: 500, statusText: 'Internal Server Error' });
      fixture.detectChanges();

      expect(getRowTexts()).toHaveLength(1);
      expect(fixture.nativeElement.querySelector('[data-testid="certificate-error"]')).toBeNull();
      consoleErrorSpy.mockRestore();
    });

    it('should cancel the first read of the request when a submission reads it again', async () => {
      setCsrUploadEnabled(true);
      fixture.detectChanges();
      httpTestingController
        .match(req => req.url.includes(`/applications/${applicationId}/certificates`))
        .forEach(req => req.flush({ data: [fakeCertificate()], metadata: { paginateMetaData: { totalElements: 1 } } }));
      const firstRead = httpTestingController.expectOne(`${TESTING_BASE_URL}/applications/${applicationId}/certificate-request`);

      getSubmitCsrButton()!.click();
      fixture.detectChanges();
      const dialog = await rootLoader.getHarness(SubmitCsrDialogHarness);
      await (await dialog.csrInput())!.setValue(PEM_CSR);
      await dialog.clickSubmit();
      httpTestingController
        .expectOne(req => req.method === 'POST' && req.url.endsWith('/certificate-request'))
        .flush({ id: 'csr-1', csr: PEM_CSR, status: 'PENDING' }, { status: 201, statusText: 'Created' });
      fixture.detectChanges();
      await fixture.whenStable();

      const secondRead = httpTestingController.expectOne(req => req.method === 'GET' && req.url.endsWith('/certificate-request'));
      expect(firstRead.cancelled).toBe(true);
      secondRead.flush(PENDING_REQUEST);
      fixture.detectChanges();

      expect(getPendingRequestText()).toContain('Pending');
    });

    it('should keep the confirmation until it is dismissed', async () => {
      setCsrUploadEnabled(true);
      await initWithCertificates([fakeCertificate()]);
      fixture.componentInstance.isCsrSubmitted.set(true);
      fixture.detectChanges();

      fixture.nativeElement.querySelector('[data-testid="csr-submitted-dismiss"]').click();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('[data-testid="csr-submitted-message"]')).toBeNull();
    });

    it('should hide the previous confirmation when another request is started', async () => {
      setCsrUploadEnabled(true);
      await initWithCertificates([fakeCertificate()]);
      fixture.componentInstance.isCsrSubmitted.set(true);
      fixture.detectChanges();

      getSubmitCsrButton()!.click();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('[data-testid="csr-submitted-message"]')).toBeNull();
      await (await rootLoader.getHarness(SubmitCsrDialogHarness)).clickCancel();
    });

    it('should not confirm anything when the dialog is cancelled', async () => {
      setCsrUploadEnabled(true);
      await initWithCertificates([fakeCertificate()]);

      getSubmitCsrButton()!.click();
      fixture.detectChanges();
      await (await rootLoader.getHarness(SubmitCsrDialogHarness)).clickCancel();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('[data-testid="csr-submitted-message"]')).toBeNull();
    });
  });

  it('should keep certificate untouched when first delete confirmation is cancelled', async () => {
    const certificate = fakeCertificate();
    await initWithCertificates([certificate]);

    await clickDeleteButton();

    const confirmDialog = await getConfirmDialog();
    expect(confirmDialog).not.toBeNull();
    expect(await confirmDialog?.getTitle()).toBe('Delete certificate');
    await confirmDialog?.cancel();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(await getConfirmDialog()).toBeNull();
    httpTestingController.expectNone(req => req.method === 'DELETE');
    expect(fixture.componentInstance.activeCertificates().map(cert => cert.id)).toEqual([certificate.id]);
  });

  it('should delete a non-last-active certificate after the initial confirmation', async () => {
    const certificates = [
      fakeCertificate({ id: 'cert-1', name: 'Certificate 1' }),
      fakeCertificate({ id: 'cert-2', name: 'Certificate 2' }),
    ];
    await initWithCertificates(certificates, 2);

    await clickDeleteButton();

    const confirmDialog = await getConfirmDialog();
    await confirmDialog?.confirm();

    expect(await getConfirmDialog()).toBeNull();
    httpTestingController.expectNone(`${TESTING_BASE_URL}/applications/${applicationId}/certificates?page=1&size=${certificates.length}`);

    httpTestingController
      .expectOne({
        url: `${TESTING_BASE_URL}/applications/${applicationId}/certificates/cert-1`,
        method: 'DELETE',
      })
      .flush(null);

    flushCertificatesRequest([certificates[1]], 1);

    expect(fixture.componentInstance.activeCertificates().map(cert => cert.id)).toEqual(['cert-2']);
  });

  it('should require a final warning confirmation before deleting the last active certificate', async () => {
    const certificate = fakeCertificate();
    await initWithCertificates([certificate]);

    await clickDeleteButton();

    const firstConfirmDialog = await getConfirmDialog();
    expect(await firstConfirmDialog?.getTitle()).toBe('Delete certificate');
    await firstConfirmDialog?.confirm();

    httpTestingController.expectNone(req => req.method === 'DELETE');
    flushCertificatesRequest([certificate], 1);

    const warningDialog = await getConfirmDialog();
    expect(warningDialog).not.toBeNull();
    expect(await warningDialog?.getTitle()).toBe('Warning');
    expect(await warningDialog?.getContent()).toContain(
      'There is no active certificate in case you proceed with the deletion. Do you want to proceed?',
    );
    httpTestingController.expectNone(req => req.method === 'DELETE');

    await warningDialog?.confirm();

    httpTestingController
      .expectOne({
        url: `${TESTING_BASE_URL}/applications/${applicationId}/certificates/${certificate.id}`,
        method: 'DELETE',
      })
      .flush(null);

    flushCertificatesRequest([], 0);

    expect(fixture.componentInstance.activeCertificates()).toEqual([]);
  });

  it('should keep the last active certificate untouched when the warning is cancelled', async () => {
    const certificate = fakeCertificate();
    await initWithCertificates([certificate]);

    await clickDeleteButton();

    const firstConfirmDialog = await getConfirmDialog();
    await firstConfirmDialog?.confirm();

    flushCertificatesRequest([certificate], 1);

    const warningDialog = await getConfirmDialog();
    expect(warningDialog).not.toBeNull();
    await warningDialog?.cancel();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(await getConfirmDialog()).toBeNull();
    httpTestingController.expectNone(req => req.method === 'DELETE');
    expect(fixture.componentInstance.activeCertificates().map(cert => cert.id)).toEqual([certificate.id]);
  });

  it('should delete a certificate from history after confirmation', async () => {
    const activeCertificate = fakeCertificate({ id: 'cert-active', status: 'ACTIVE' });
    const historyCertificate = fakeCertificate({ id: 'cert-history', status: 'REVOKED', name: 'Revoked certificate' });
    await initWithCertificates([activeCertificate, historyCertificate], 2);

    await clickHistoryTab();
    await clickHistoryDeleteButton();

    const confirmDialog = await getConfirmDialog();
    expect(confirmDialog).not.toBeNull();
    expect(await confirmDialog?.getTitle()).toBe('Delete certificate');
    await confirmDialog?.confirm();

    expect(await getConfirmDialog()).toBeNull();
    httpTestingController.expectNone(`${TESTING_BASE_URL}/applications/${applicationId}/certificates?page=1&size=2`);

    httpTestingController
      .expectOne({
        url: `${TESTING_BASE_URL}/applications/${applicationId}/certificates/${historyCertificate.id}`,
        method: 'DELETE',
      })
      .flush(null);

    flushCertificatesRequest([activeCertificate], 1);

    expect(fixture.componentInstance.historyCertificates()).toEqual([]);
  });

  it('should show a persistent inline error when certificate deletion fails', async () => {
    const certificates = [fakeCertificate({ id: 'cert-1' }), fakeCertificate({ id: 'cert-2' })];
    await initWithCertificates(certificates, 2);

    await clickDeleteButton();

    const confirmDialog = await getConfirmDialog();
    await confirmDialog?.confirm();
    httpTestingController.expectNone(`${TESTING_BASE_URL}/applications/${applicationId}/certificates?page=1&size=${certificates.length}`);

    httpTestingController
      .expectOne({
        url: `${TESTING_BASE_URL}/applications/${applicationId}/certificates/${certificates[0].id}`,
        method: 'DELETE',
      })
      .flush({ error: 'Delete failed' }, { status: 500, statusText: 'Internal Server Error' });

    fixture.detectChanges();
    await fixture.whenStable();

    expect(getErrorMessage()?.textContent).toContain('An error occurred while deleting the certificate. Please try again');
    expect(fixture.componentInstance.activeCertificates().map(cert => cert.id)).toEqual(['cert-1', 'cert-2']);
  });

  it('should show why the backend refused the certificate deletion', async () => {
    const refusal = 'the last active certificate cannot be removed while the application has federated mTLS subscriptions';
    const certificates = [fakeCertificate({ id: 'cert-1' }), fakeCertificate({ id: 'cert-2' })];
    await initWithCertificates(certificates, 2);

    await clickDeleteButton();
    const confirmDialog = await getConfirmDialog();
    await confirmDialog?.confirm();

    httpTestingController
      .expectOne({
        url: `${TESTING_BASE_URL}/applications/${applicationId}/certificates/${certificates[0].id}`,
        method: 'DELETE',
      })
      .flush({ errors: [{ code: 'errors.validation', message: refusal, status: '400' }] }, { status: 400, statusText: 'Bad Request' });

    fixture.detectChanges();
    await fixture.whenStable();

    expect(getErrorMessage()?.textContent).toContain(refusal);
  });

  it('should clear delete error when retrying certificate deletion', async () => {
    const certificates = [fakeCertificate({ id: 'cert-1' }), fakeCertificate({ id: 'cert-2' })];
    await initWithCertificates(certificates, 2);

    await failDeleteAttempt(certificates[0]);
    expect(getErrorMessage()?.textContent).toContain('An error occurred while deleting the certificate. Please try again');

    await clickDeleteButton();

    expect(getErrorMessage()).toBeNull();

    const confirmDialog = await getConfirmDialog();
    await confirmDialog?.cancel();
  });

  it('should clear delete error after a successful certificates reload', async () => {
    const certificates = [fakeCertificate({ id: 'cert-1' }), fakeCertificate({ id: 'cert-2' })];
    await initWithCertificates(certificates, 2);

    await failDeleteAttempt(certificates[0]);
    expect(getErrorMessage()?.textContent).toContain('An error occurred while deleting the certificate. Please try again');

    fixture.componentInstance.loadCertificates();
    flushCertificatesRequest(certificates, 2);

    expect(getErrorMessage()).toBeNull();
  });

  function flushCertificatesRequest(data: ClientCertificate[] = [], totalElements = data.length, page = 1, size = 10): void {
    httpTestingController
      .expectOne({
        url: `${TESTING_BASE_URL}/applications/${applicationId}/certificates?page=${page}&size=${size}`,
        method: 'GET',
      })
      .flush({
        data,
        metadata: { paginateMetaData: { totalElements } },
      });
    fixture.detectChanges();
  }

  async function clickDeleteButton(index = 0): Promise<void> {
    const deleteButtons = fixture.nativeElement.querySelectorAll('[data-testid="paginated-table-action-delete-certificate-button"]');
    (deleteButtons[index] as HTMLButtonElement | undefined)?.click();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function clickHistoryDeleteButton(index = 0): Promise<void> {
    const deleteButtons = fixture.nativeElement.querySelectorAll(
      '[data-testid="paginated-table-action-delete-history-certificate-button"]',
    );
    (deleteButtons[index] as HTMLButtonElement | undefined)?.click();
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function clickHistoryTab(): Promise<void> {
    const harness = await TestbedHarnessEnvironment.harnessForFixture(fixture, ApplicationTabSettingsCertificatesHarness);
    await harness.clickTab('history');
    fixture.detectChanges();
    await fixture.whenStable();
    flushCertificatesRequest(fixture.componentInstance.certificates(), fixture.componentInstance.totalElements());
  }

  function flushCertificateRequest(certificateRequest: ClientCertificateRequest | null): void {
    httpTestingController
      .match(req => req.method === 'GET' && req.url.endsWith(`/applications/${applicationId}/certificate-request`))
      .forEach(req =>
        certificateRequest
          ? req.flush(certificateRequest)
          : req.flush({ errors: [{ code: 'ClientCertificateRequest.notFound' }] }, { status: 404, statusText: 'Not Found' }),
      );
  }

  async function getConfirmDialog(): Promise<ConfirmDialogHarness | null> {
    return rootLoader.getHarnessOrNull(ConfirmDialogHarness);
  }

  async function failDeleteAttempt(certificate: ClientCertificate): Promise<void> {
    await clickDeleteButton();

    const confirmDialog = await getConfirmDialog();
    await confirmDialog?.confirm();

    httpTestingController
      .expectOne({
        url: `${TESTING_BASE_URL}/applications/${applicationId}/certificates/${certificate.id}`,
        method: 'DELETE',
      })
      .flush({ error: 'Delete failed' }, { status: 500, statusText: 'Internal Server Error' });

    fixture.detectChanges();
    await fixture.whenStable();
  }

  function getErrorMessage(): HTMLElement | null {
    return fixture.nativeElement.querySelector('[data-testid="certificate-error"]');
  }
});
