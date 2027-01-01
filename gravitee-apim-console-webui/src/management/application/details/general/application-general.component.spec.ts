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
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { HttpTestingController } from '@angular/common/http/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatIconTestingModule } from '@angular/material/icon/testing';
import { InteractivityChecker } from '@angular/cdk/a11y';
import { GioConfirmAndValidateDialogHarness, GioConfirmDialogHarness, GioSaveBarHarness } from '@gravitee/ui-particles-angular';
import { MatInputHarness } from '@angular/material/input/testing';
import { MatButtonHarness } from '@angular/material/button/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { MatDialog } from '@angular/material/dialog';
import { MatDialogHarness } from '@angular/material/dialog/testing';
import { EMPTY, of } from 'rxjs';

import { ApplicationGeneralComponent } from './application-general.component';
import { ApplicationGeneralModule } from './application-general.module';
import { AddCertificateDialogComponent } from './add-certificate-dialog/add-certificate-dialog.component';
import { CertificateDetailDialogComponent } from './certificate-detail-dialog/certificate-detail-dialog.component';

import { CONSTANTS_TESTING, GioTestingModule } from '../../../../shared/testing';
import { fakeApplication, fakeApplicationType } from '../../../../entities/application/Application.fixture';
import { Application, ApplicationType } from '../../../../entities/application/Application';
import { GioPermissionService, GioTestingPermissionProvider } from '../../../../shared/components/gio-permission/gio-permission.service';
import { ClientCertificate, ClientCertificateStatus } from '../../../../entities/application/ClientCertificate';
import { SnackBarService } from '../../../../services-ngx/snack-bar.service';

describe('ApplicationGeneralInfoComponent', () => {
  const APPLICATION_ID = 'id_test';

  let fixture: ComponentFixture<ApplicationGeneralComponent>;
  let loader: HarnessLoader;
  let rootLoader: HarnessLoader;
  let httpTestingController: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [NoopAnimationsModule, GioTestingModule, ApplicationGeneralModule, MatIconTestingModule],
      providers: [
        {
          provide: GioTestingPermissionProvider,
          useValue: ['application-definition-u', 'application-definition-d', 'application-definition-c', 'application-definition-r'],
        },
      ],
    })
      .overrideProvider(InteractivityChecker, {
        useValue: {
          isFocusable: () => true, // This traps focus checks and so avoid warnings when dealing with
          isTabbable: () => true, // This traps focus checks and so avoid warnings when dealing with
        },
      })
      .overrideProvider(ActivatedRoute, { useValue: { snapshot: { params: { applicationId: APPLICATION_ID } } } });
  });

  beforeEach(() => {
    fixture = TestBed.createComponent(ApplicationGeneralComponent);
    loader = TestbedHarnessEnvironment.loader(fixture);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);
    httpTestingController = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  afterEach(() => {
    jest.clearAllMocks();
    httpTestingController.verify();
  });

  describe('Application General details', () => {
    it('should edit application details', async () => {
      const applicationDetails = fakeApplication({ type: 'NATIVE' });
      const applicationType = fakeApplicationType();
      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const nameInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName="name"]' }));
      expect(await nameInput.getValue()).toEqual('Default application');
      await nameInput.setValue('new test name');

      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/applications/${applicationDetails.id}`);
      expect(req.request.method).toEqual('PUT');
      expect(req.request.body).toEqual({
        api_key_mode: 'UNSPECIFIED',
        background: undefined,
        description: 'My default application',
        disable_membership_notifications: undefined,
        domain: undefined,
        name: 'new test name',
        picture: undefined,
        groups: ['f1194262-9157-4986-9942-629157f98682'],
        settings: {
          oauth: {
            additional_client_metadata: {},
            application_type: 'id_test',
            client_id: 'test_client_id',
            client_secret: 'test_client_secret',
            grant_types: ['authorization_code', 'refresh_token', 'password', 'implicit'],
            redirect_uris: ['https://apim-master-console.team-apim.gravitee.dev/'],
            renew_client_secret_supported: false,
            response_types: ['code', 'token', 'id_token'],
          },
        },
      });
    });
  });

  describe('Application General details when 0Auth2 integration enabled', () => {
    it('should edit 0Auth2 form details', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();
      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const nameInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName="client_id"]' }));
      expect(await nameInput.getValue()).toEqual('');
      await nameInput.setValue('123');

      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/applications/${applicationDetails.id}`);
      expect(req.request.method).toEqual('PUT');
      expect(req.request.body).toEqual({
        api_key_mode: 'UNSPECIFIED',
        background: undefined,
        description: 'My default application',
        name: 'Default application',
        picture: undefined,
        groups: ['f1194262-9157-4986-9942-629157f98682'],
        settings: {
          app: {
            client_id: '123',
          },
        },
      });
    });

    it('should trim leading and trailing whitespace from client_id', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();
      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();

      const clientIdInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName="client_id"]' }));
      await clientIdInput.setValue('  my-client-id  ');

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/applications/${applicationDetails.id}`);
      expect(req.request.method).toEqual('PUT');
      expect(req.request.body.settings.app.client_id).toEqual('my-client-id');
    });
  });

  describe('Application General details when OpenID Connect integration enabled', () => {
    it('should edit OpenID Connect form details', async () => {
      const applicationDetails = fakeApplication({ type: 'NATIVE' });
      const applicationType = fakeApplicationType();
      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const nameInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName="client_id"]' }));
      expect(await nameInput.getValue()).toEqual('test_client_id');
      await nameInput.setValue('123');

      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/applications/${applicationDetails.id}`);
      expect(req.request.method).toEqual('PUT');
      expect(req.request.body).toEqual({
        api_key_mode: 'UNSPECIFIED',
        background: undefined,
        description: 'My default application',
        disable_membership_notifications: undefined,
        domain: undefined,
        name: 'Default application',
        picture: undefined,
        groups: ['f1194262-9157-4986-9942-629157f98682'],
        settings: {
          oauth: {
            additional_client_metadata: {},
            application_type: 'id_test',
            client_id: '123',
            client_secret: 'test_client_secret',
            grant_types: ['authorization_code', 'refresh_token', 'password', 'implicit'],
            redirect_uris: ['https://apim-master-console.team-apim.gravitee.dev/'],
            renew_client_secret_supported: false,
            response_types: ['code', 'token', 'id_token'],
          },
        },
      });
    });
  });

  describe('Certificate table', () => {
    it('should display certificates in the table', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();
      const certificates: ClientCertificate[] = [
        {
          id: 'cert-1',
          name: 'My Certificate',
          createdAt: '2026-01-15T10:00:00Z',
          certificateExpiration: '2027-01-15T10:00:00Z',
          endsAt: '2027-01-15T10:00:00Z',
          status: ClientCertificateStatus.ACTIVE,
        },
        {
          id: 'cert-2',
          name: 'Old Certificate',
          createdAt: '2025-06-01T10:00:00Z',
          certificateExpiration: '2026-06-01T10:00:00Z',
          endsAt: '2026-06-01T10:00:00Z',
          status: ClientCertificateStatus.REVOKED,
        },
      ];

      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest(certificates);
      fixture.detectChanges();
      await waitImageCheck();

      const rows = fixture.nativeElement.querySelectorAll('.tls-card__table tr[mat-row]');
      expect(rows.length).toBe(2);
    });

    it('should display empty state when no certificates', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();

      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();

      const emptyMessage = fixture.nativeElement.querySelector('[data-testid="no-certificates-message"]');
      expect(emptyMessage).toBeTruthy();
      expect(emptyMessage.textContent).toContain('No mTLS certificates added');
    });

    it('should_open_detail_dialog_when_clicking_view_button', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();
      const certificates: ClientCertificate[] = [
        {
          id: 'cert-1',
          name: 'My Certificate',
          createdAt: '2026-01-15T10:00:00Z',
          certificateExpiration: '2027-01-15T10:00:00Z',
          endsAt: '2027-01-15T10:00:00Z',
          subject: 'CN=test-subject',
          issuer: 'CN=test-issuer',
          status: ClientCertificateStatus.ACTIVE,
        },
      ];

      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest(certificates);
      fixture.detectChanges();
      await waitImageCheck();

      const matDialog = TestBed.inject(MatDialog);
      const openSpy = jest.spyOn(matDialog, 'open').mockReturnValue({ afterClosed: () => EMPTY } as any);

      const viewButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid="view-certificate-button"]' }));
      await viewButton.click();

      expect(openSpy).toHaveBeenCalledWith(
        CertificateDetailDialogComponent,
        expect.objectContaining({
          data: expect.objectContaining({
            id: 'cert-1',
            name: 'My Certificate',
            subject: 'CN=test-subject',
            issuer: 'CN=test-issuer',
          }),
        }),
      );
    });

    it('should show add certificate button', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();

      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();

      const addButton = fixture.nativeElement.querySelector('[data-testid="add-certificate-button"]');
      expect(addButton).toBeTruthy();
    });
  });

  describe('Delete certificate', () => {
    it('should_delete_certificate_after_confirmation', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();
      const certificates: ClientCertificate[] = [
        {
          id: 'cert-1',
          name: 'My Certificate',
          createdAt: '2026-01-15T10:00:00Z',
          certificateExpiration: '2027-01-15T10:00:00Z',
          endsAt: '2027-01-15T10:00:00Z',
          status: ClientCertificateStatus.ACTIVE,
        },
      ];

      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest(certificates);
      fixture.detectChanges();
      await waitImageCheck();

      const deleteButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid="delete-certificate-button"]' }));
      await deleteButton.click();

      const confirmDialog = await rootLoader.getHarness(GioConfirmDialogHarness);
      await confirmDialog.confirm();

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.baseURL}/applications/${APPLICATION_ID}/certificates/cert-1`,
          method: 'DELETE',
        })
        .flush(null);

      expectListCertificatesRequest([]);
    });
  });

  describe('Certificates of a federated mTLS subscription', () => {
    const certificate = (overrides: Partial<ClientCertificate> = {}): ClientCertificate => ({
      id: 'cert-1',
      name: 'My Certificate',
      createdAt: '2026-01-15T10:00:00',
      certificateExpiration: '2027-03-20T10:00:00',
      status: ClientCertificateStatus.ACTIVE,
      ...overrides,
    });

    const init = async (certificates: ClientCertificate[]) => {
      expectListApplicationRequest(fakeApplication({ type: 'SIMPLE' }));
      expectApplicationTypeRequest(fakeApplicationType());
      expectListCertificatesRequest(certificates);
      fixture.detectChanges();
      await waitImageCheck();
    };

    const deleteFirstCertificate = async (response: { warning: string } | null) => {
      const [deleteButton] = await loader.getAllHarnesses(MatButtonHarness.with({ selector: '[data-testid="delete-certificate-button"]' }));
      await deleteButton.click();
      await (await rootLoader.getHarness(GioConfirmDialogHarness)).confirm();
      httpTestingController
        .expectOne({ url: `${CONSTANTS_TESTING.env.baseURL}/applications/${APPLICATION_ID}/certificates/cert-1`, method: 'DELETE' })
        .flush(response);
      expectListCertificatesRequest([certificate({ id: 'cert-2' })]);
      fixture.detectChanges();
    };

    const warningBanner = (): HTMLElement => fixture.nativeElement.querySelector('[data-testid="certificate-deletion-warning"]');

    it.each([
      [
        'the format rule',
        "Certificate refused by the federated mTLS rules: the CN 'a b' must only contain letters, digits, '.', '-' and '_'",
      ],
      ['the collision', "Certificate refused by the federated mTLS rules: the CN 'orders' is reserved"],
      [
        'the two ways out of a different CN',
        'Certificate refused by the federated mTLS rules: different CN. Keep the CN, or close the subscription',
      ],
    ])('should show %s of a refused certificate as the API returns it', async (_, message) => {
      await init([]);
      jest.spyOn(TestBed.inject(MatDialog), 'open').mockReturnValue({ afterClosed: () => of({ name: 'New', certificate: 'PEM' }) } as any);

      await (await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid="add-certificate-button"]' }))).click();
      httpTestingController
        .expectOne({ url: `${CONSTANTS_TESTING.env.baseURL}/applications/${APPLICATION_ID}/certificates`, method: 'POST' })
        .flush({ message }, { status: 400, statusText: 'Bad Request' });
      fixture.detectChanges();

      expect(document.body.textContent).toContain(message);
    });

    it('should show the X.509 expiry next to the Gravitee dates', async () => {
      await init([
        certificate({ startsAt: '2026-02-01T10:00:00', endsAt: '2026-11-30T10:00:00' }),
        certificate({ id: 'cert-2', certificateExpiration: undefined }),
      ]);

      const cells = (column: string) =>
        [...fixture.nativeElement.querySelectorAll(`.tls-card__table .mat-column-${column}`)].map(cell =>
          (cell.children.length ? [...cell.children] : [cell]).map(node => node.textContent.replace(/\s+/g, ' ').trim()).join(' '),
        );
      expect(cells('endsAt')).toEqual(['Certificate expiry (X.509)', 'Mar 20, 2027, 10:00:00 AM', '—']);
      expect(cells('graviteeDates')).toEqual([
        'Active in Gravitee',
        'From Feb 1, 2026, 10:00:00 AM Until Nov 30, 2026, 10:00:00 AM',
        'No end date',
      ]);
    });

    it('should keep the warning of a deletion on the page until it is dismissed', async () => {
      await init([certificate(), certificate({ id: 'cert-2' })]);

      await deleteFirstCertificate({ warning: 'The broker still accepts the deleted certificate' });

      expect(warningBanner().textContent).toContain('The broker still accepts the deleted certificate');
      expect(warningBanner().getAttribute('role')).toEqual('alert');

      await (await loader.getHarness(MatButtonHarness.with({ text: 'Dismiss warning' }))).click();
      expect(warningBanner()).toBeNull();
    });

    it('should not show a warning when the deletion returns none', async () => {
      await init([certificate(), certificate({ id: 'cert-2' })]);

      await deleteFirstCertificate(null);

      expect(warningBanner()).toBeNull();
    });
  });

  describe('Add certificate dialog targeting', () => {
    it('should_target_active_cert_when_both_active_and_active_with_end_exist', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();
      const certificates: ClientCertificate[] = [
        {
          id: 'cert-old',
          name: 'First Certificate (rotated)',
          createdAt: '2025-06-01T10:00:00Z',
          certificateExpiration: '2027-06-01T10:00:00Z',
          endsAt: '2026-06-01T10:00:00Z',
          status: ClientCertificateStatus.ACTIVE_WITH_END,
        },
        {
          id: 'cert-new',
          name: 'Second Certificate (current)',
          createdAt: '2026-01-15T10:00:00Z',
          certificateExpiration: '2027-01-15T10:00:00Z',
          status: ClientCertificateStatus.ACTIVE,
        },
      ];

      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest(certificates);
      fixture.detectChanges();
      await waitImageCheck();

      const matDialog = TestBed.inject(MatDialog);
      const openSpy = jest.spyOn(matDialog, 'open').mockReturnValue({ afterClosed: () => EMPTY } as any);

      const addButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid="add-certificate-button"]' }));
      await addButton.click();

      expect(openSpy).toHaveBeenCalledWith(
        AddCertificateDialogComponent,
        expect.objectContaining({
          data: expect.objectContaining({
            hasActiveCertificates: true,
            activeCertificateId: 'cert-new',
          }),
        }),
      );
    });

    it('should_target_newest_active_with_end_cert_when_no_active_cert_exists', async () => {
      const applicationDetails = fakeApplication({ type: 'SIMPLE' });
      const applicationType = fakeApplicationType();
      const certificates: ClientCertificate[] = [
        {
          id: 'cert-older',
          name: 'Older Certificate',
          createdAt: '2025-01-01T10:00:00Z',
          certificateExpiration: '2027-01-01T10:00:00Z',
          endsAt: '2026-12-01T10:00:00Z',
          status: ClientCertificateStatus.ACTIVE_WITH_END,
        },
        {
          id: 'cert-newer',
          name: 'Newer Certificate',
          createdAt: '2025-06-01T10:00:00Z',
          certificateExpiration: '2027-06-01T10:00:00Z',
          endsAt: '2027-01-01T10:00:00Z',
          status: ClientCertificateStatus.ACTIVE_WITH_END,
        },
      ];

      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest(certificates);
      fixture.detectChanges();
      await waitImageCheck();

      const matDialog = TestBed.inject(MatDialog);
      const openSpy = jest.spyOn(matDialog, 'open').mockReturnValue({ afterClosed: () => EMPTY } as any);

      const addButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid="add-certificate-button"]' }));
      await addButton.click();

      expect(openSpy).toHaveBeenCalledWith(
        AddCertificateDialogComponent,
        expect.objectContaining({
          data: expect.objectContaining({
            hasActiveCertificates: true,
            activeCertificateId: 'cert-newer',
          }),
        }),
      );
    });
  });

  describe('Delete the application', () => {
    const ARCHIVE_URL = `${CONSTANTS_TESTING.env.v2BaseURL}/applications/${APPLICATION_ID}/_archive`;
    const NOTICE = 'Any mTLS subscription to a Solace API is closed too.';
    let navigate: jest.SpyInstance;
    let snackBarError: jest.SpyInstance;

    beforeEach(async () => {
      navigate = jest.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      snackBarError = jest.spyOn(TestBed.inject(SnackBarService), 'error');
      expectListApplicationRequest(fakeApplication());
      expectApplicationTypeRequest(fakeApplicationType());
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();
      await (await loader.getHarness(MatButtonHarness.with({ text: 'Delete' }))).click();
    });

    const expectSubscriptionsRequest = () =>
      httpTestingController.expectOne(
        `${CONSTANTS_TESTING.env.baseURL}/applications/${APPLICATION_ID}/subscriptions?page=1&size=200&status=ACCEPTED,PAUSED,PENDING&security_types=MTLS`,
      );
    const subscriptions = (definitionVersion: string, total_elements = 1) => ({
      data: [{ id: 'sub', api: 'api' }],
      metadata: { api: { name: 'API', definitionVersion } },
      page: { current: 1, per_page: 200, size: 1, total_elements, total_pages: 1 },
    });
    const confirm = async () => (await rootLoader.getHarness(GioConfirmAndValidateDialogHarness)).confirm();

    it.each([
      ['an mTLS subscription to a federated API', subscriptions('FEDERATED'), true],
      ['an mTLS subscription to another API', subscriptions('V4'), false],
      ['more mTLS subscriptions than were read', subscriptions('V4', 201), true],
    ])('should say what happens to the broker client usernames with %s', async (_, page, warned) => {
      expectSubscriptionsRequest().flush(page);

      const text = await (await rootLoader.getHarness(MatDialogHarness)).getContentText();
      expect(text.includes(NOTICE)).toEqual(warned);
      expect(text.includes('The broker client username may be deleted')).toEqual(warned);
    });

    it('should warn when the subscriptions cannot be read', async () => {
      expectSubscriptionsRequest().flush({ message: 'No' }, { status: 403, statusText: 'Forbidden' });

      expect(await (await rootLoader.getHarness(MatDialogHarness)).getContentText()).toContain(NOTICE);
    });

    it('should archive once confirmed, and leave the page', async () => {
      expectSubscriptionsRequest().flush(subscriptions('V4'));
      await confirm();

      const req = httpTestingController.expectOne(ARCHIVE_URL);
      expect(req.request.method).toEqual('POST');
      req.flush(null);
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(await rootLoader.getAllHarnesses(MatDialogHarness)).toHaveLength(0);
    });

    it('should not archive when the confirmation is closed', async () => {
      expectSubscriptionsRequest().flush(subscriptions('V4'));
      await (await rootLoader.getHarness(MatDialogHarness)).close();

      httpTestingController.expectNone(ARCHIVE_URL);
      expect(navigate).not.toHaveBeenCalled();
    });

    it('should archive with the acknowledgement the API asks for', async () => {
      expectSubscriptionsRequest().flush(subscriptions('FEDERATED'));
      await confirm();
      httpTestingController
        .expectOne(ARCHIVE_URL)
        .flush(
          { message: 'Access may remain', technicalCode: 'subscription.acknowledgementRequired' },
          { status: 400, statusText: 'Bad Request' },
        );
      expect(navigate).not.toHaveBeenCalled();

      await (await rootLoader.getHarness(GioConfirmDialogHarness)).confirm();
      httpTestingController.expectOne(`${ARCHIVE_URL}?acknowledged=true`).flush(null);
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(snackBarError).not.toHaveBeenCalled();
    });

    describe('when Solace cannot confirm a close', () => {
      const refuseClose = () =>
        httpTestingController
          .expectOne(ARCHIVE_URL)
          .flush(
            { message: 'Still active', technicalCode: 'subscription.closeRefusedByProvider' },
            { status: 400, statusText: 'Bad Request' },
          );

      it('should offer to close in Gravitee only to a user with the permission', async () => {
        TestBed.inject(GioPermissionService)._setPermissions(['application-definition-d', 'environment-federated_subscription-u']);
        expectSubscriptionsRequest().flush(subscriptions('FEDERATED'));
        await confirm();
        refuseClose();

        await (await rootLoader.getHarness(GioConfirmDialogHarness)).confirm();
        httpTestingController
          .expectOne(`${ARCHIVE_URL}?closeInGraviteeOnly=true`)
          .flush(
            { message: 'Access may remain', technicalCode: 'subscription.acknowledgementRequired' },
            { status: 400, statusText: 'Bad Request' },
          );
        await (await rootLoader.getHarness(GioConfirmDialogHarness)).confirm();
        httpTestingController.expectOne(`${ARCHIVE_URL}?acknowledged=true&closeInGraviteeOnly=true`).flush(null);
        expect(navigate).toHaveBeenCalledTimes(1);
        expect(snackBarError).not.toHaveBeenCalled();
      });

      it.each([['application-definition-d'], ['environment-federated_subscription-r']])(
        'should only show the message to a user with %s',
        async permission => {
          TestBed.inject(GioPermissionService)._setPermissions([permission]);
          expectSubscriptionsRequest().flush(subscriptions('FEDERATED'));
          await confirm();
          refuseClose();

          expect(await rootLoader.getAllHarnesses(MatDialogHarness)).toHaveLength(0);
          expect(snackBarError).toHaveBeenCalledWith('Still active');
          expect(navigate).not.toHaveBeenCalled();
        },
      );
    });

    it('should show the message of a refusal', async () => {
      expectSubscriptionsRequest().flush(subscriptions('V4'));
      await confirm();
      httpTestingController.expectOne(ARCHIVE_URL).flush({ message: 'Refused' }, { status: 400, statusText: 'Bad Request' });

      expect(snackBarError).toHaveBeenCalledWith('Refused');
      expect(navigate).not.toHaveBeenCalled();
    });

    it('should read the application again when the answer is lost', async () => {
      expectSubscriptionsRequest().flush(subscriptions('V4'));
      await confirm();
      httpTestingController.expectOne(ARCHIVE_URL).flush(null, { status: 504, statusText: 'Gateway Timeout' });

      expect(snackBarError).toHaveBeenCalledWith(expect.stringContaining('The result is not known'));
      expect(navigate).not.toHaveBeenCalled();
      expectListApplicationRequest(fakeApplication({ status: 'ARCHIVED' }));
      expectListCertificatesRequest([]);
      expect(fixture.componentInstance.isReadOnly).toBe(true);
    });
  });

  describe('Application General details status is ARCHIVED', () => {
    it('details form should be set to readonly', async () => {
      const applicationDetails = fakeApplication({ status: 'ARCHIVED' });
      const applicationType = fakeApplicationType();
      expectListApplicationRequest(applicationDetails);
      expectApplicationTypeRequest(applicationType);
      expectListCertificatesRequest([]);
      fixture.detectChanges();
      await waitImageCheck();

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const nameInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName="client_id"]' }));
      expect(await nameInput.isDisabled()).toEqual(true);

      const addButton = fixture.nativeElement.querySelector('[data-testid="add-certificate-button"]');
      expect(addButton).toBeFalsy();
    });
  });

  function expectListApplicationRequest(applicationDetails: Application) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.baseURL}/applications/${APPLICATION_ID}`,
        method: 'GET',
      })
      .flush(applicationDetails);
  }

  function expectApplicationTypeRequest(applicationType: ApplicationType) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.baseURL}/applications/${APPLICATION_ID}/configuration`,
        method: 'GET',
      })
      .flush(applicationType);
  }

  function expectListCertificatesRequest(certificates: ClientCertificate[]) {
    httpTestingController
      .expectOne({
        url: `${CONSTANTS_TESTING.env.baseURL}/applications/${APPLICATION_ID}/certificates?page=1&size=100`,
        method: 'GET',
      })
      .flush({
        data: certificates,
        page: { current: 1, per_page: 100, size: certificates.length, total_elements: certificates.length, total_pages: 1 },
      });
  }
});

const waitImageCheck = () => new Promise(resolve => setTimeout(resolve, 1));
