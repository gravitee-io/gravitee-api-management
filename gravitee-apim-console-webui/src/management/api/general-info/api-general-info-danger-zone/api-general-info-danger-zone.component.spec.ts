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
import { MatIconTestingModule } from '@angular/material/icon/testing';
import { InteractivityChecker } from '@angular/cdk/a11y';
import { MatButtonHarness } from '@angular/material/button/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatDialogHarness } from '@angular/material/dialog/testing';
import { GioConfirmAndValidateDialogHarness, GioConfirmDialogHarness, LICENSE_CONFIGURATION_TESTING } from '@gravitee/ui-particles-angular';
import { HarnessLoader } from '@angular/cdk/testing';
import { SimpleChange } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { of } from 'rxjs';

import { ApiGeneralInfoDangerZoneComponent } from './api-general-info-danger-zone.component';

import { SnackBarService } from '../../../../services-ngx/snack-bar.service';
import { EnvironmentSettingsService } from '../../../../services-ngx/environment-settings.service';
import { ClassicPortalOnlyBannerHarness } from '../../../../shared/components/classic-portal-only-banner/classic-portal-only-banner.component.harness';
import { ApiGeneralInfoModule } from '../api-general-info.module';
import { CONSTANTS_TESTING, GioTestingModule } from '../../../../shared/testing';
import { Api, fakeApiFederated, fakeApiV2, fakeApiV4 } from '../../../../entities/management-api-v2';
import { GioTestingPermissionProvider } from '../../../../shared/components/gio-permission/gio-permission.service';
import { Constants } from '../../../../entities/Constants';

describe('ApiGeneralInfoDangerZoneComponent', () => {
  const API_ID = 'apiId';

  let fixture: ComponentFixture<ApiGeneralInfoDangerZoneComponent>;
  let loader: HarnessLoader;
  let rootLoader: HarnessLoader;
  let httpTestingController: HttpTestingController;
  let routerNavigateSpy: jest.SpyInstance;
  let component: ApiGeneralInfoDangerZoneComponent;
  let portalNextEnabled = false;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [NoopAnimationsModule, GioTestingModule, ApiGeneralInfoModule, MatIconTestingModule],
      providers: [
        { provide: GioTestingPermissionProvider, useValue: ['api-definition-u', 'api-definition-d'] },
        {
          provide: 'LicenseConfiguration',
          useValue: LICENSE_CONFIGURATION_TESTING,
        },
        {
          provide: Constants,
          useValue: {
            ...CONSTANTS_TESTING,
            env: {
              ...CONSTANTS_TESTING.env,
              settings: {
                ...CONSTANTS_TESTING.env.settings,
                apiReview: {
                  enabled: true,
                },
              },
            },
            org: {
              ...CONSTANTS_TESTING.org,
              settings: {
                ...CONSTANTS_TESTING.org.settings,
                emulateV4Engine: {
                  defaultValue: 'v4-emulation-engine',
                },
              },
            },
          },
        },
        {
          provide: EnvironmentSettingsService,
          useValue: { isPortalNextEnabled: () => of(portalNextEnabled) },
        },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { params: { envHrid: 'test-env' } } },
        },
      ],
    }).overrideProvider(InteractivityChecker, {
      useValue: {
        isFocusable: () => true, // This traps focus checks and so avoid warnings when dealing with
      },
    });
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  const createComponent = (api: Api) => {
    fixture = TestBed.createComponent(ApiGeneralInfoDangerZoneComponent);
    loader = TestbedHarnessEnvironment.loader(fixture);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);

    httpTestingController = TestBed.inject(HttpTestingController);
    const router = TestBed.inject(Router);
    routerNavigateSpy = jest.spyOn(router, 'navigate');
    component = fixture.componentInstance;
    component.api = api;
    fixture.detectChanges();
    component.ngOnChanges({ api: {} as SimpleChange });
    jest.spyOn(component.reloadDetails, 'emit');
  };

  it('should ask for review', async () => {
    const api = fakeApiV2({
      id: API_ID,
      workflowState: 'DRAFT',
    });
    createComponent(api);

    const button = await loader.getHarness(MatButtonHarness.with({ text: 'Ask for a review' }));
    await button.click();

    const confirmDialog = await rootLoader.getHarness(MatDialogHarness.with({ selector: '#reviewApiDialog' }));
    const confirmDialogSwitchButton = await confirmDialog.getHarness(MatButtonHarness.with({ text: 'Ask for review' }));
    await confirmDialogSwitchButton.click();

    httpTestingController
      .expectOne({
        method: 'POST',
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/reviews/_ask`,
      })
      .flush({});

    expect(component.reloadDetails.emit).toHaveBeenCalled();
  });

  it('should start the api', async () => {
    const api = fakeApiV2({
      id: API_ID,
      state: 'STOPPED',
    });
    createComponent(api);

    const button = await loader.getHarness(MatButtonHarness.with({ text: 'Start the API' }));
    await button.click();

    const confirmDialog = await rootLoader.getHarness(MatDialogHarness.with({ selector: '#lifecycleDialog' }));
    const confirmDialogSwitchButton = await confirmDialog.getHarness(MatButtonHarness.with({ text: 'Start' }));
    await confirmDialogSwitchButton.click();

    httpTestingController
      .expectOne({
        method: 'POST',
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/_start`,
      })
      .flush({});

    expect(component.reloadDetails.emit).toHaveBeenCalled();
  });

  it('should stop the api', async () => {
    const api = fakeApiV2({
      id: API_ID,
      state: 'STARTED',
    });
    createComponent(api);

    const button = await loader.getHarness(MatButtonHarness.with({ text: 'Stop the API' }));
    await button.click();

    const confirmDialog = await rootLoader.getHarness(MatDialogHarness.with({ selector: '#lifecycleDialog' }));
    const confirmDialogSwitchButton = await confirmDialog.getHarness(MatButtonHarness.with({ text: 'Stop' }));
    await confirmDialogSwitchButton.click();

    httpTestingController
      .expectOne({
        method: 'POST',
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/_stop`,
      })
      .flush({});

    expect(component.reloadDetails.emit).toHaveBeenCalled();
  });

  it('should publish the api', async () => {
    const api = fakeApiV2({
      id: API_ID,
      lifecycleState: 'CREATED',
    });
    createComponent(api);

    const button = await loader.getHarness(MatButtonHarness.with({ text: 'Publish the API' }));
    await button.click();

    const confirmDialog = await rootLoader.getHarness(MatDialogHarness.with({ selector: '#apiLifecycleDialog' }));
    const confirmDialogSwitchButton = await confirmDialog.getHarness(MatButtonHarness.with({ text: 'Publish' }));
    await confirmDialogSwitchButton.click();

    expectApiGetRequest(api);
    const req = httpTestingController.expectOne({ method: 'PUT', url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}` });
    expect(req.request.body.lifecycleState).toEqual('PUBLISHED');
    req.flush({});

    expect(component.reloadDetails.emit).toHaveBeenCalled();
  });

  it('should not display the upgrade banner', async () => {
    const api = fakeApiV2({
      id: API_ID,
      lifecycleState: 'CREATED',
    });

    createComponent(api);

    const upgradeButton = fixture.debugElement.query(
      elem => elem.name === 'button' && elem.nativeElement.textContent === 'Request upgrade',
    );
    expect(upgradeButton).toBeNull();
  });

  it('should display the upgrade banner', async () => {
    const api = fakeApiV4({
      id: API_ID,
      lifecycleState: 'CREATED',
    });

    createComponent(api);
    expectApiVerifyDeployment(api, false);

    const upgradeButton = fixture.debugElement.query(
      elem => elem.name === 'button' && elem.nativeElement.textContent === 'Request upgrade',
    );
    expectLicenseGetRequest();
    expect(upgradeButton).not.toBeNull();
  });

  it('should make public the api', async () => {
    const api = fakeApiV2({
      id: API_ID,
      visibility: 'PRIVATE',
    });
    createComponent(api);

    const button = await loader.getHarness(MatButtonHarness.with({ text: 'Make Public' }));
    await button.click();

    const confirmDialog = await rootLoader.getHarness(MatDialogHarness.with({ selector: '#apiLifecycleDialog' }));
    const confirmDialogSwitchButton = await confirmDialog.getHarness(MatButtonHarness.with({ text: 'Make Public' }));
    await confirmDialogSwitchButton.click();

    expectApiGetRequest(api);
    const req = httpTestingController.expectOne({ method: 'PUT', url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}` });
    expect(req.request.body.visibility).toEqual('PUBLIC');
    req.flush({});

    expect(component.reloadDetails.emit).toHaveBeenCalled();
  });

  it('should delete the api', async () => {
    const api = fakeApiV2({
      id: API_ID,
      lifecycleState: 'CREATED',
      visibility: 'PRIVATE',
      state: 'STOPPED',
    });
    createComponent(api);

    const button = await loader.getHarness(MatButtonHarness.with({ text: 'Delete' }));
    await button.click();

    const confirmDialog = await rootLoader.getHarness(GioConfirmAndValidateDialogHarness);
    await confirmDialog.confirm();

    httpTestingController.expectOne({ method: 'DELETE', url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}` }).flush({});
    expect(routerNavigateSpy).toHaveBeenCalledWith(['..'], expect.anything());

    expect(component.reloadDetails.emit).not.toHaveBeenCalled();
  });

  describe('delete an API that may leave access in Solace', () => {
    const DELETE_URL = `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}`;
    const NOTICE = 'Any mTLS subscription to a Solace API is closed too.';
    const federatedApi = (provider: string) =>
      fakeApiFederated({ id: API_ID, originContext: { origin: 'INTEGRATION', integrationId: 'int', integrationName: 'int', provider } });
    let snackBarError: jest.SpyInstance;

    const openDialog = async (provider = 'solace') => {
      createComponent(federatedApi(provider));
      snackBarError = jest.spyOn(TestBed.inject(SnackBarService), 'error');
      await (await loader.getHarness(MatButtonHarness.with({ text: 'Delete' }))).click();
    };
    const confirm = async () => (await rootLoader.getHarness(GioConfirmAndValidateDialogHarness)).confirm();

    it.each([
      ['solace', true],
      ['aws', false],
    ])('should say what happens to the broker client usernames of a %s API: %s', async (provider, warned) => {
      await openDialog(provider);

      const text = await (await rootLoader.getHarness(MatDialogHarness)).getContentText();
      expect(text.includes(NOTICE)).toEqual(warned);
      expect(text.includes('The broker client username may be deleted')).toEqual(warned);
    });

    it('should delete with the acknowledgement the API asks for', async () => {
      await openDialog();
      await confirm();
      httpTestingController
        .expectOne({ method: 'DELETE', url: DELETE_URL })
        .flush(
          { message: 'Access may remain', technicalCode: 'subscription.acknowledgementRequired' },
          { status: 400, statusText: 'Bad Request' },
        );
      expect(routerNavigateSpy).not.toHaveBeenCalled();

      await (await rootLoader.getHarness(GioConfirmDialogHarness)).confirm();
      httpTestingController.expectOne({ method: 'DELETE', url: `${DELETE_URL}?acknowledged=true` }).flush(null);
      expect(routerNavigateSpy).toHaveBeenCalledWith(['..'], expect.anything());
    });

    it('should close the plans of a federated agent when deleting it', async () => {
      createComponent({ ...federatedApi('A2A'), definitionVersion: 'FEDERATED_AGENT' } as unknown as Api);
      await (await loader.getHarness(MatButtonHarness.with({ text: 'Delete' }))).click();
      await confirm();

      httpTestingController.expectOne({ method: 'DELETE', url: `${DELETE_URL}?closePlans=true` }).flush(null);
    });

    it('should show the message of a refusal', async () => {
      await openDialog();
      await confirm();
      httpTestingController.expectOne(DELETE_URL).flush({ message: 'Refused' }, { status: 400, statusText: 'Bad Request' });

      expect(snackBarError).toHaveBeenCalledWith('Refused');
      expect(component.reloadDetails.emit).not.toHaveBeenCalled();
    });

    it('should read the API again when the answer is lost', async () => {
      await openDialog();
      await confirm();
      httpTestingController.expectOne(DELETE_URL).flush(null, { status: 504, statusText: 'Gateway Timeout' });

      expect(snackBarError).toHaveBeenCalledWith(expect.stringContaining('The result is not known'));
      expect(component.reloadDetails.emit).toHaveBeenCalledTimes(1);
      expect(routerNavigateSpy).not.toHaveBeenCalled();
    });
  });

  it('should detach the api', async () => {
    const api = fakeApiV2({
      id: API_ID,
      originContext: { origin: 'KUBERNETES' },
    });
    createComponent(api);

    const detachButton = await loader.getHarness(MatButtonHarness.with({ text: 'Detach the API' }));
    await detachButton.click();

    const confirmDialog = await rootLoader.getHarness(GioConfirmAndValidateDialogHarness);
    await confirmDialog.confirm();

    httpTestingController.expectOne({ method: 'POST', url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/_detach` }).flush({});
    expect(routerNavigateSpy).not.toHaveBeenCalled();

    expect(component.reloadDetails.emit).toHaveBeenCalled();
  });

  it('should hide detach action when api origin context is updated', async () => {
    const api = fakeApiV2({
      id: API_ID,
      originContext: { origin: 'KUBERNETES' },
    });
    createComponent(api);

    expect(await loader.getAllHarnesses(MatButtonHarness.with({ text: 'Detach the API' }))).toHaveLength(1);

    component.api = fakeApiV2({ id: API_ID, originContext: { origin: 'MANAGEMENT' } });
    component.ngOnChanges({ api: new SimpleChange(api, component.api, false) });
    fixture.detectChanges();

    expect(await loader.getAllHarnesses(MatButtonHarness.with({ text: 'Detach the API' }))).toHaveLength(0);
  });

  it('should show detach action', async () => {
    const api = fakeApiV2({
      id: API_ID,
      originContext: { origin: 'KUBERNETES' },
    });
    createComponent(api);

    const detachButtons = await loader.getAllHarnesses(MatButtonHarness.with({ text: 'Detach the API' }));

    expect(detachButtons.length).toBe(1);
  });

  it('should not show detach action', async () => {
    const api = fakeApiV2({
      id: API_ID,
      originContext: { origin: 'MANAGEMENT' },
    });
    createComponent(api);

    const detachButtons = await loader.getAllHarnesses(MatButtonHarness.with({ text: 'Detach the API' }));

    expect(detachButtons.length).toBe(0);
  });

  describe('Classic Developer Portal Only banner', () => {
    it('should show banner when portalNext is enabled and publish action is present', async () => {
      portalNextEnabled = true;
      const api = fakeApiV2({ id: API_ID, lifecycleState: 'CREATED' });
      createComponent(api);

      const banner = await loader.getHarness(ClassicPortalOnlyBannerHarness);
      expect(await banner.isBannerContentVisible()).toBe(true);
    });

    it('should show banner when portalNext is enabled and visibility action is present', async () => {
      portalNextEnabled = true;
      const api = fakeApiV2({ id: API_ID, visibility: 'PRIVATE', lifecycleState: 'PUBLISHED' });
      createComponent(api);

      const banner = await loader.getHarness(ClassicPortalOnlyBannerHarness);
      expect(await banner.isBannerContentVisible()).toBe(true);
    });

    it('should hide banner when portalNext is disabled', async () => {
      portalNextEnabled = false;
      const api = fakeApiV2({ id: API_ID, lifecycleState: 'CREATED' });
      createComponent(api);

      const banner = await loader.getHarness(ClassicPortalOnlyBannerHarness);
      expect(await banner.isBannerContentVisible()).toBe(false);
    });

    it('should hide banner when no portal-affecting actions are visible', async () => {
      portalNextEnabled = true;
      // DEPRECATED api with DRAFT workflowState: canChangeApiLifecycle=false, canChangeVisibilityToPublic=false, canChangeVisibilityToPrivate=false
      const api = fakeApiV2({ id: API_ID, lifecycleState: 'DEPRECATED', workflowState: 'DRAFT' });
      createComponent(api);

      const banners = await loader.getAllHarnesses(ClassicPortalOnlyBannerHarness);
      for (const banner of banners) {
        expect(await banner.isBannerContentVisible()).toBe(false);
      }
    });

    it('should hide settings action when environment-settings permission is missing', async () => {
      portalNextEnabled = true;
      // GioTestingPermissionProvider only provides api-definition-u and api-definition-d, no environment-settings
      const api = fakeApiV2({ id: API_ID, lifecycleState: 'CREATED' });
      createComponent(api);

      const banner = await loader.getHarness(ClassicPortalOnlyBannerHarness);
      expect(await banner.isBannerContentVisible()).toBe(true);
      expect(await banner.isSettingsActionVisible()).toBe(false);
    });

    it('should show settings action when user has required environment permissions', async () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, {
        useValue: ['api-definition-u', 'api-definition-d', 'environment-settings-r', 'environment-documentation-r'],
      });
      portalNextEnabled = true;
      const api = fakeApiV2({ id: API_ID, lifecycleState: 'CREATED' });
      createComponent(api);

      const banner = await loader.getHarness(ClassicPortalOnlyBannerHarness);
      expect(await banner.isBannerContentVisible()).toBe(true);
      expect(await banner.isSettingsActionVisible()).toBe(true);
    });
  });

  function expectApiGetRequest(api: Api) {
    httpTestingController.expectOne({ url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}`, method: 'GET' }).flush(api);
    fixture.detectChanges();
  }

  function expectApiVerifyDeployment(api: Api, ok: boolean) {
    httpTestingController.expectOne({ url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${api.id}/deployments/_verify`, method: 'GET' }).flush({
      ok,
    });
    fixture.detectChanges();
  }

  function expectLicenseGetRequest() {
    httpTestingController.expectOne({ url: LICENSE_CONFIGURATION_TESTING.resourceURL, method: 'GET' }).flush({ features: [], packs: [] });
  }
});
