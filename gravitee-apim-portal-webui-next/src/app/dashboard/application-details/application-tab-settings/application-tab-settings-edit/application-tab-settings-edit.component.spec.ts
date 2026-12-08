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
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router } from '@angular/router';
import { of } from 'rxjs';

import { ApplicationTabSettingsEditComponent } from './application-tab-settings-edit.component';
import { ApplicationTabSettingsEditHarness } from './application-tab-settings-edit.harness';
import { fakeApplication, fakeSimpleApplicationType } from '../../../../../entities/application/application.fixture';
import { fakeUserApplicationPermissions } from '../../../../../entities/permission/permission.fixtures';
import { ApplicationCertificateService } from '../../../../../services/application-certificate.service';
import { ApplicationService } from '../../../../../services/application.service';
import { ConfigService } from '../../../../../services/config.service';

describe('ApplicationTabSettingsEditComponent', () => {
  const APPLICATION_ID = 'test-app-id';
  const simpleApplication = fakeApplication({
    id: APPLICATION_ID,
    name: 'Simple application',
    applicationType: 'SIMPLE',
    settings: {
      app: {
        type: 'mobile',
        client_id: 'test-client-id',
      },
    },
  });

  let fixture: ComponentFixture<ApplicationTabSettingsEditComponent>;
  let component: ApplicationTabSettingsEditComponent;

  async function init(
    configuration: object = {},
    options: {
      application?: ReturnType<typeof fakeApplication>;
      save?: jest.Mock;
      permissions?: ReturnType<typeof fakeUserApplicationPermissions>;
    } = {},
  ) {
    TestBed.resetTestingModule();

    const application = options.application ?? simpleApplication;
    const save = options.save ?? jest.fn().mockReturnValue(of(application));

    await TestBed.configureTestingModule({
      imports: [ApplicationTabSettingsEditComponent, NoopAnimationsModule],
      providers: [
        { provide: ConfigService, useValue: { configuration } },
        {
          provide: ApplicationCertificateService,
          useValue: { list: jest.fn().mockReturnValue(of({ data: [] })), getCertificateRequest: jest.fn().mockReturnValue(of(null)) },
        },
        { provide: ApplicationService, useValue: { get: () => of(application), save } },
        { provide: Router, useValue: { url: '/', navigate: jest.fn().mockResolvedValue(true) } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ApplicationTabSettingsEditComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('applicationId', APPLICATION_ID);
    fixture.componentRef.setInput('applicationTypeConfiguration', fakeSimpleApplicationType());
    fixture.componentRef.setInput('userApplicationPermissions', options.permissions ?? fakeUserApplicationPermissions());
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function getEditHarness(): Promise<ApplicationTabSettingsEditHarness> {
    return TestbedHarnessEnvironment.harnessForFixture(fixture, ApplicationTabSettingsEditHarness);
  }

  describe('mtlsEnabled', () => {
    it('should return true when mtls is enabled', async () => {
      await init({ portalNext: { mtls: { enabled: true } } });

      expect((component as unknown as { mtlsEnabled: boolean }).mtlsEnabled).toBe(true);
    });

    it('should return false when mtls is disabled', async () => {
      await init({ portalNext: { mtls: { enabled: false } } });

      expect((component as unknown as { mtlsEnabled: boolean }).mtlsEnabled).toBe(false);
    });

    it('should return false when mtls config is absent', async () => {
      await init({});

      expect((component as unknown as { mtlsEnabled: boolean }).mtlsEnabled).toBe(false);
    });
  });

  describe('certificate signing request', () => {
    const csrAndMtlsEnabled = { portalNext: { mtls: { enabled: true }, csrUpload: { enabled: true } } };
    const canUpdate = fakeUserApplicationPermissions({ DEFINITION: ['R', 'U'] });

    function getSubmitCsrButton(): HTMLElement | null {
      return fixture.nativeElement.querySelector('[data-testid="submit-csr-button"]');
    }

    it('should offer a CSR on an application managed by the console', async () => {
      await init(csrAndMtlsEnabled, {
        application: fakeApplication({ ...simpleApplication, origin: 'MANAGEMENT' }),
        permissions: canUpdate,
      });

      expect(getSubmitCsrButton()).toBeTruthy();
    });

    it('should not offer a CSR on an application managed by Kubernetes', async () => {
      await init(csrAndMtlsEnabled, {
        application: fakeApplication({ ...simpleApplication, origin: 'KUBERNETES' }),
        permissions: canUpdate,
      });

      expect(getSubmitCsrButton()).toBeNull();
      expect(fixture.nativeElement.querySelector('[data-testid="upload-certificate-button"]')).toBeTruthy();
    });
  });

  describe('submit action', () => {
    it('should close the edit view after a successful save', async () => {
      const savedApplication = fakeApplication({
        ...simpleApplication,
        name: 'Saved application',
      });
      const save = jest.fn().mockReturnValue(of(savedApplication));
      await init({}, { application: simpleApplication, save });
      const editClosedSpy = jest.fn();
      component.editClosed.subscribe(editClosedSpy);
      const editHarness = await getEditHarness();

      await editHarness.changeName('Saved application');
      await editHarness.saveApplication();
      await fixture.whenStable();

      expect(save).toHaveBeenCalled();
      expect(editClosedSpy).toHaveBeenCalled();
    });
  });

  describe('cancel action', () => {
    it('should close the edit view when the cancel button is clicked', async () => {
      await init();
      const editClosedSpy = jest.fn();
      component.editClosed.subscribe(editClosedSpy);
      const editHarness = await getEditHarness();

      await editHarness.cancelChanges();

      expect(editClosedSpy).toHaveBeenCalled();
    });
  });
});
