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
import { PortalSettings } from 'src/entities/portal/portalSettings';

import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { HttpTestingController } from '@angular/common/http/testing';
import { HarnessLoader } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { MatIconTestingModule } from '@angular/material/icon/testing';
import { InteractivityChecker } from '@angular/cdk/a11y';
import { MatButtonHarness } from '@angular/material/button/testing';
import {
  GioConfirmDialogHarness,
  GioFormTagsInputHarness,
  GioLicenseService,
  GioLicenseTestingModule,
  GioSaveBarHarness,
  License,
} from '@gravitee/ui-particles-angular';
import { MatInputHarness } from '@angular/material/input/testing';
import { MatSlideToggleHarness } from '@angular/material/slide-toggle/testing';
import { SpanHarness } from '@gravitee/ui-particles-angular/testing';
import { of } from 'rxjs';

import { PortalSettingsComponent } from './portal-settings.component';
import { PortalSettingsModule } from './portal-settings.module';
import { PortalSettingsHarness } from './portal-settings.harness';

import { SnackBarService } from '../../../services-ngx/snack-bar.service';
import { CONSTANTS_TESTING, GioTestingModule } from '../../../shared/testing';
import { GioTestingPermission, GioTestingPermissionProvider } from '../../../shared/components/gio-permission/gio-permission.service';
import { fakePortalSettings } from '../../../entities/portal/portalSettings.fixture';

describe('PortalSettingsComponent', () => {
  let fixture: ComponentFixture<PortalSettingsComponent>;
  let loader: HarnessLoader;
  let httpTestingController: HttpTestingController;
  let portalSettingsMock;
  let componentHarness: PortalSettingsHarness;
  const removedBannerMessage = [
    'This tech preview feature',
    "is new! We're gathering feedback on it to make it even better,",
    'so it may change as we make improvements.',
  ].join(' ');

  const init = async (
    permissions: GioTestingPermission = ['environment-settings-u'],
    licence: License = {
      tier: 'galaxy',
      packs: ['', ''],
      features: [''],
      isExpired: false,
    },
  ) => {
    await TestBed.configureTestingModule({
      imports: [NoopAnimationsModule, GioTestingModule, PortalSettingsModule, MatIconTestingModule, GioLicenseTestingModule],
      providers: [
        {
          provide: GioTestingPermissionProvider,
          useValue: [...permissions],
        },
        {
          provide: GioLicenseService,
          useValue: {
            openDialog: jest.fn(),
            getLicense$: () => of(licence),
          },
        },
      ],
    })
      .overrideProvider(InteractivityChecker, {
        useValue: {
          isFocusable: () => true, // This traps focus checks and so avoid warnings when dealing with
          isTabbable: () => true, // This traps focus checks and so avoid warnings when dealing with
        },
      })
      .compileComponents();
    fixture = TestBed.createComponent(PortalSettingsComponent);
    loader = TestbedHarnessEnvironment.loader(fixture);
    httpTestingController = TestBed.inject(HttpTestingController);
    componentHarness = await TestbedHarnessEnvironment.harnessForFixture(fixture, PortalSettingsHarness);

    fixture.detectChanges();
  };

  afterEach(() => {
    jest.clearAllMocks();
    httpTestingController.verify();
  });

  describe('Portal settings form', () => {
    beforeEach(async () => {
      await init();
    });

    it('display settings form and edit Company field', async () => {
      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const companyInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName=apikeyHeader' }));
      await companyInput.setValue('Test company');
      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body).toEqual({
        ...portalSettingsMock,
        portal: {
          ...portalSettingsMock.portal,
          apikeyHeader: 'Test company',
        },
      });
    });

    it('display settings form and edit Console fields', async () => {
      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const keylessPlansToggle = await loader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid="keyless-plans-toggle"]' }));
      expect(await keylessPlansToggle.isChecked()).toBe(false);

      await keylessPlansToggle.toggle();
      expect(await keylessPlansToggle.isChecked()).toBe(true);

      const allowOriginInput = await loader.getHarness(GioFormTagsInputHarness.with({ selector: '[formControlName="labelsDictionary"]' }));
      expect(await allowOriginInput.isDisabled()).toEqual(false);
      await allowOriginInput.addTag('toto');

      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body).toEqual({
        ...portalSettingsMock,
        api: {
          ...portalSettingsMock.api,
          labelsDictionary: ['test', 'toto'],
        },
        plan: {
          security: {
            ...portalSettingsMock.plan.security,
            keyless: {
              enabled: true,
            },
          },
        },
      });
    });

    it('display settings form and edit Portal fields', async () => {
      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const urlInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName=url' }));
      await urlInput.setValue('Test api');
      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body).toEqual({
        ...portalSettingsMock,
        portal: {
          ...portalSettingsMock.portal,
          url: 'Test api',
        },
      });
    });

    it('display settings form and edit Portal Next fields', async () => {
      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const toggle = await loader.getHarness(MatSlideToggleHarness.with({ selector: '#enable-portal-next' }));
      await toggle.toggle();
      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body).toEqual({
        ...portalSettingsMock,
        portalNext: {
          access: {
            enabled: false,
          },
          mtls: {
            enabled: false,
          },
          analytics: {
            enabled: false,
          },
          aiWorkspaces: {
            enabled: false,
          },
          skipLoginWithSingleIdp: {
            enabled: false,
          },
          applications: {
            membership: {
              enabled: false,
              transferOwnership: { enabled: false },
              invitations: { enabled: false },
            },
          },
          catalog: {
            fuzzySearch: { enabled: false },
          },
          banner: {
            ...portalSettingsMock.portalNext.banner,
            enabled: true,
            title: 'testTitle',
            subtitle: 'testSubtitle',
          },
        },
      });
    });

    it('does not display Portal Next settings moved to Portal Settings', async () => {
      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);

      expect(await loader.getAllHarnesses(MatSlideToggleHarness.with({ selector: '#enable-portal-next-mtls' }))).toHaveLength(0);
      expect(await loader.getAllHarnesses(MatSlideToggleHarness.with({ selector: '#enable-portal-next-analytics' }))).toHaveLength(0);
      expect(await loader.getAllHarnesses(MatSlideToggleHarness.with({ selector: '#portal-next-search-fuzzy' }))).toHaveLength(0);
      expect(await loader.getAllHarnesses(MatSlideToggleHarness.with({ selector: '#enable-portal-next-member-mapping' }))).toHaveLength(0);
      expect(await loader.getAllHarnesses(MatSlideToggleHarness.with({ selector: '#enable-portal-next-transfer-ownership' }))).toHaveLength(
        0,
      );
      expect(await loader.getAllHarnesses(MatSlideToggleHarness.with({ selector: '#enable-portal-next-invitations' }))).toHaveLength(0);
    });

    it('should disable Portal Next action buttons when New Developer Portal is disabled and enable them again when it is enabled', async () => {
      portalSettingsMock = fakePortalSettings();
      portalSettingsMock.portal.url = 'https://portal.example.com';
      portalSettingsMock.portalNext.access.enabled = false;
      expectPortalSettingsGetRequest(portalSettingsMock);

      const portalNextToggle = await loader.getHarness(MatSlideToggleHarness.with({ selector: '#enable-portal-next' }));
      const openWebsiteButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid="open-website"]' }));
      const openSettingsButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid="open-settings"]' }));

      expect(await openWebsiteButton.isDisabled()).toEqual(true);
      expect(await openSettingsButton.isDisabled()).toEqual(true);

      await portalNextToggle.toggle();

      expect(await openWebsiteButton.isDisabled()).toEqual(false);
      expect(await openSettingsButton.isDisabled()).toEqual(false);
      expect(await (await openSettingsButton.host()).getAttribute('href')).toEqual('/DEFAULT/_portal/settings');
    });

    it('display settings form and edit CORS fields', async () => {
      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const apikeyHeaderInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName=maxAge' }));
      await apikeyHeaderInput.setValue('10');
      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body).toEqual({
        ...portalSettingsMock,
        cors: {
          ...portalSettingsMock.cors,
          maxAge: 10,
        },
      });
    });

    it('display settings form and edit SMTP fields', async () => {
      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const apikeyHeaderInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName=protocol' }));
      await apikeyHeaderInput.setValue('Test protocol');
      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body).toEqual({
        ...portalSettingsMock,
        email: {
          ...portalSettingsMock.email,
          protocol: 'Test protocol',
        },
      });
    });

    it('display settings form and edit Documentation field', async () => {
      const message = 'Page not found';

      portalSettingsMock = fakePortalSettings();
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const pageNotFoundMessageInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName=pageNotFoundMessage' }));
      await pageNotFoundMessageInput.setValue(message);
      expect(await saveBar.isSubmitButtonInvalid()).toEqual(false);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body).toEqual({
        ...portalSettingsMock,
        documentation: {
          ...portalSettingsMock.documentation,
          pageNotFoundMessage: message,
        },
      });
    });
  });
  describe('Portal next setting form', () => {
    beforeEach(async () => {
      await init();
    });
    it('should show portal next settings if settings have "access.enabled = true"', async () => {
      portalSettingsMock = fakePortalSettings({
        portalNext: {
          access: { enabled: true },
          banner: {
            enabled: true,
            title: 'testTitle',
            subtitle: 'testSubtitle',
          },
        },
      });
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const toggle = await loader.getHarness(MatSlideToggleHarness.with({ selector: '#enable-portal-next' }));
      expect(await toggle.isChecked()).toBe(true);
    });

    it('should not show tech preview banner in Portal Next settings', async () => {
      portalSettingsMock = fakePortalSettings({
        portalNext: {
          access: { enabled: true },
          banner: {
            enabled: true,
            title: 'testTitle',
            subtitle: 'testSubtitle',
          },
        },
      });
      expectPortalSettingsGetRequest(portalSettingsMock);
      fixture.detectChanges();

      expect(fixture.nativeElement.textContent).not.toContain(removedBannerMessage);
    });

    it('should not show portal next settings if settings does not include: "access.enabled"', async () => {
      portalSettingsMock = fakePortalSettings({
        portalNext: {
          access: { enabled: false },
          banner: {
            enabled: false,
            title: 'testTitle',
            subtitle: 'testSubtitle',
          },
        },
      });
      expectPortalSettingsGetRequest(portalSettingsMock);

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      const toggle = await loader.getHarness(MatSlideToggleHarness.with({ selector: '#enable-portal-next' }));
      expect(await toggle.isChecked()).toBe(false);
    });
  });

  describe('Portal next setting form', () => {
    beforeEach(async () => {
      await init(['environment-integration-u'], {
        tier: 'oss',
        packs: [],
        features: [],
      });
    });

    it('should not show portal next settings if license is oss', async () => {
      portalSettingsMock = fakePortalSettings({
        portalNext: {
          access: { enabled: true },
          banner: {
            enabled: false,
            title: 'testTitle',
            subtitle: 'testSubtitle',
          },
        },
      });
      expectPortalSettingsGetRequest(portalSettingsMock);
      const saveBar = await loader.getHarness(GioSaveBarHarness);
      expect(await saveBar.isVisible()).toBe(false);

      expect(fixture.nativeElement.querySelector('.portal__form_card')).toBeNull();
    });

    it('applies to both portals is present', async () => {
      const appliesToBothPortals = 'Applies to both portals';
      portalSettingsMock = fakePortalSettings({
        portalNext: {
          access: { enabled: true },
        },
      });
      expectPortalSettingsGetRequest(portalSettingsMock);
      expect(await componentHarness.getBadgeWarningText()).toEqual(appliesToBothPortals);
      expect(await componentHarness.getBadgeIcon()).toBeTruthy();
    });

    it('applies to both portals is absent', async () => {
      portalSettingsMock = fakePortalSettings({
        portalNext: {
          access: { enabled: false },
        },
      });
      expectPortalSettingsGetRequest(portalSettingsMock);

      const badgeWarning = await componentHarness.getBadgeWarningText().catch(() => null);
      const badgeIcon = await componentHarness.getBadgeIcon().catch(() => null);

      expect(badgeWarning).toBeNull();
      expect(badgeIcon).toBeNull();
    });
  });

  describe('main portal URL', () => {
    const url = `${CONSTANTS_TESTING.env.baseURL}/settings`;
    const resetUrl = `${url}/portal-next/default-at-root/reset`;
    const rootToggle = () => loader.getHarness(MatSlideToggleHarness.with({ selector: '[data-testid="portal-next-default-at-root"]' }));
    const resetButton = () => loader.getHarnessOrNull(MatButtonHarness.with({ text: 'Reset to deployment default' }));
    const submit = async () => (await loader.getHarness(GioSaveBarHarness)).clickSubmit();
    const settings = (value: boolean | null) =>
      fakePortalSettings({
        portalNext: { access: { enabled: true } },
        portalNextDefaultAtRoot: value,
        portalNextDefaultAtRootInherited: value === null,
      });

    it('shows inheritance until a preference is selected and can choose Classic directly', async () => {
      await init();
      expectPortalSettingsGetRequest(settings(null));
      expect(await componentHarness.getRootPreferenceHint()).toContain('Inherited from deployment');
      expect(await resetButton()).toBeNull();
      await (await loader.getHarness(MatButtonHarness.with({ text: 'Use Classic' }))).click();
      await submit();
      const req = httpTestingController.expectOne({ method: 'POST', url });
      expect(req.request.body.portalNextDefaultAtRoot).toBe(false);
      expect(req.request.body).not.toHaveProperty('portalNextDefaultAtRootInherited');
    });

    it('sends the existing writable settings unchanged when only Next is selected', async () => {
      await init();
      const initial = settings(null);
      delete initial.portalNextDefaultAtRoot;
      expectPortalSettingsGetRequest(initial);
      await (await rootToggle()).check();
      await submit();
      const req = httpTestingController.expectOne({ method: 'POST', url });
      const expected = { ...initial, portalNextDefaultAtRoot: true };
      delete expected.portalNextDefaultAtRootInherited;
      expect(req.request.body).toEqual(expected);
    });

    it('keeps the preference untouched when editing other fields after undoing a toggle', async () => {
      await init();
      expectPortalSettingsGetRequest(settings(false));
      const toggle = await rootToggle();
      await toggle.check();
      await toggle.uncheck();
      await (await loader.getHarness(MatInputHarness.with({ selector: '[formControlName="apikeyHeader"]' }))).setValue('Changed header');
      await submit();
      const req = httpTestingController.expectOne({ method: 'POST', url });
      expect(req.request.body).not.toHaveProperty('portalNextDefaultAtRoot');
      expect(req.request.body.portal.apikeyHeader).toBe('Changed header');
    });

    it('allows enabling access and selecting Next in one save', async () => {
      await init();
      const initial = settings(null);
      initial.portalNext.access.enabled = false;
      expectPortalSettingsGetRequest(initial);
      expect(await (await rootToggle()).isDisabled()).toBe(true);
      await (await loader.getHarness(MatSlideToggleHarness.with({ selector: '#enable-portal-next' }))).check();
      await (await rootToggle()).check();
      await submit();
      const req = httpTestingController.expectOne({ method: 'POST', url });
      expect(req.request.body.portalNext.access.enabled).toBe(true);
      expect(req.request.body.portalNextDefaultAtRoot).toBe(true);
    });

    it('shows inheritance and reports a refresh error when the reset succeeded but the environment cache failed', async () => {
      await init();
      expectPortalSettingsGetRequest(settings(true));
      const snackBar = TestBed.inject(SnackBarService);
      const error = jest.spyOn(snackBar, 'error');
      const success = jest.spyOn(snackBar, 'success');

      await (await resetButton()).click();
      httpTestingController.expectOne({ method: 'POST', url: resetUrl }).flush(settings(null));
      httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/portal`).flush({}, { status: 500, statusText: 'Server error' });
      expectPortalSettingsGetRequest(settings(null));

      expect(await componentHarness.getRootPreferenceHint()).toContain('Inherited from deployment');
      expect(await resetButton()).toBeNull();
      expect(error).toHaveBeenCalledWith('Main portal URL reset. Reload this page to refresh the environment configuration.');
      expect(success).not.toHaveBeenCalled();
      httpTestingController.expectNone(resetUrl);
    });

    it('keeps the explicit choice when resetting fails', async () => {
      await init();
      expectPortalSettingsGetRequest(settings(true));
      const error = jest.spyOn(TestBed.inject(SnackBarService), 'error');
      await (await resetButton()).click();
      httpTestingController
        .expectOne({ method: 'POST', url: resetUrl })
        .flush({ message: 'Reset denied' }, { status: 403, statusText: 'Forbidden' });
      expect(error).toHaveBeenCalledWith('Reset denied');
      expect(await (await rootToggle()).isChecked()).toBe(true);
      expect(await resetButton()).not.toBeNull();
    });

    it('saves Next with access locked on, then reloads the current environment', async () => {
      await init();
      const initial = settings(null);
      initial.metadata.readonly.push('portal.next.access.enabled');
      expectPortalSettingsGetRequest(initial);
      const toggle = await rootToggle();
      expect(await toggle.isDisabled()).toBe(false);
      await toggle.check();
      await submit();
      const req = httpTestingController.expectOne({ method: 'POST', url });
      expect(req.request.body.portalNextDefaultAtRoot).toBe(true);
      expect(req.request.body.portalNext.access.enabled).toBe(true);
      req.flush(settings(true));
      httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/portal`).flush({});
      expectPortalSettingsGetRequest(settings(true));
      expect(await (await rootToggle()).isChecked()).toBe(true);
      expect(await resetButton()).not.toBeNull();
      expect(await (await loader.getHarness(GioSaveBarHarness)).isVisible()).toBe(false);
    });

    it('keeps edits after a rejected save and blocks submission while saving', async () => {
      await init();
      expectPortalSettingsGetRequest(settings(true));
      const error = jest.spyOn(TestBed.inject(SnackBarService), 'error');
      await (await rootToggle()).uncheck();
      await submit();
      const req = httpTestingController.expectOne({ method: 'POST', url });
      expect(req.request.body.portalNextDefaultAtRoot).toBe(false);
      expect(await (await loader.getHarness(GioSaveBarHarness)).isSubmitButtonInvalid()).toBe(true);
      req.flush({ message: 'Update denied' }, { status: 403, statusText: 'Forbidden' });
      expect(error).toHaveBeenCalledWith('Update denied');
      expect(await (await rootToggle()).isChecked()).toBe(false);
      expect(await (await loader.getHarness(GioSaveBarHarness)).isVisible()).toBe(true);
    });

    it('disables the preference with access off and preserves the stored choice', async () => {
      await init();
      expectPortalSettingsGetRequest(settings(true));
      const access = await loader.getHarness(MatSlideToggleHarness.with({ selector: '#enable-portal-next' }));
      await access.uncheck();
      expect(await (await rootToggle()).isDisabled()).toBe(true);
      expect(await resetButton()).toBeNull();
      await submit();
      const req = httpTestingController.expectOne({ method: 'POST', url });
      expect(req.request.body).not.toHaveProperty('portalNextDefaultAtRoot');
      expect(req.request.body.portalNext.access.enabled).toBe(false);
    });

    it('keeps the preference read-only without update permission', async () => {
      await init(['environment-settings-r']);
      expectPortalSettingsGetRequest(settings(false));
      expect(await (await rootToggle()).isDisabled()).toBe(true);
      expect(await resetButton()).toBeNull();
    });

    it('confirms discarding unsaved edits and resets to inherited without a full settings POST', async () => {
      await init();
      expectPortalSettingsGetRequest(settings(false));
      const input = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName="apikeyHeader"]' }));
      await input.setValue('Unrelated edit');
      await (await resetButton()).click();
      const dialogs = TestbedHarnessEnvironment.documentRootLoader(fixture);
      await (await dialogs.getHarness(GioConfirmDialogHarness)).cancel();
      httpTestingController.expectNone(resetUrl);
      expect(await input.getValue()).toBe('Unrelated edit');
      await (await resetButton()).click();
      await (await dialogs.getHarness(GioConfirmDialogHarness)).confirm();
      const reset = httpTestingController.expectOne({ method: 'POST', url: resetUrl });
      expect(reset.request.body).toBeNull();
      reset.flush(settings(null));
      httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/portal`).flush({});
      expectPortalSettingsGetRequest(settings(null));
      expect(await componentHarness.getRootPreferenceHint()).toContain('Inherited from deployment');
      expect(await resetButton()).toBeNull();
    });
  });

  describe('branded senders', () => {
    beforeEach(async () => {
      await init();
    });

    it('should render the branded senders control enabled when emailing is on and not read-only', async () => {
      const settings = fakePortalSettings();
      settings.email.enabled = true;
      expectPortalSettingsGetRequest(settings);

      const addConfigurationButton = await loader.getHarness(MatButtonHarness.with({ selector: '.branded-senders__add' }));
      expect(await addConfigurationButton.isDisabled()).toBe(false);
    });

    it('should disable branded senders when emailing is off', async () => {
      const settings = fakePortalSettings();
      settings.email.enabled = false;
      expectPortalSettingsGetRequest(settings);

      const addConfigurationButton = await loader.getHarness(MatButtonHarness.with({ selector: '.branded-senders__add' }));
      expect(await addConfigurationButton.isDisabled()).toBe(true);
    });

    it('should disable branded senders when email.branded_senders is read-only', async () => {
      const settings = fakePortalSettings();
      settings.email.enabled = true;
      settings.metadata.readonly.push('email.branded_senders');
      expectPortalSettingsGetRequest(settings);

      const addConfigurationButton = await loader.getHarness(MatButtonHarness.with({ selector: '.branded-senders__add' }));
      expect(await addConfigurationButton.isDisabled()).toBe(true);
    });

    it('should round-trip branded senders from a populated GET through save at env scope', async () => {
      const settings = fakePortalSettings();
      settings.email.enabled = true;
      settings.email.brandedSenders = [{ domains: ['example.com'], from: 'noreply@example.com', subject: '[Example] %s' }];
      expectPortalSettingsGetRequest(settings);

      const domainsInput = await loader.getHarness(GioFormTagsInputHarness.with({ selector: '[formControlName="domains"]' }));
      await domainsInput.addTag('example.org');

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body.email.brandedSenders).toEqual([
        { domains: ['example.com', 'example.org'], from: 'noreply@example.com', subject: '[Example] %s' },
      ]);
    });
  });

  describe('branded senders permissions', () => {
    it('should disable branded senders when the user lacks environment-settings update permission', async () => {
      await init([]);
      const settings = fakePortalSettings();
      settings.email.enabled = true;
      expectPortalSettingsGetRequest(settings);

      const addConfigurationButton = await loader.getHarness(MatButtonHarness.with({ selector: '.branded-senders__add' }));
      expect(await addConfigurationButton.isDisabled()).toBe(true);
    });
  });

  describe('branded senders reset', () => {
    const resetButton = () => loader.getHarnessOrNull(MatButtonHarness.with({ selector: '[data-testid="reset-branded-senders"]' }));

    const overriddenSettings = () => {
      const settings = fakePortalSettings();
      settings.email.enabled = true;
      settings.email.brandedSenders = [{ domains: ['example.com'], from: 'noreply@example.com', subject: '' }];
      settings.email.brandedSendersInherited = false;
      return settings;
    };

    it('should show the reset button when there is an environment-level override', async () => {
      await init();
      expectPortalSettingsGetRequest(overriddenSettings());

      expect(await resetButton()).not.toBeNull();
    });

    it('should hide the reset button when the value is inherited from the organization', async () => {
      await init();
      const settings = fakePortalSettings();
      settings.email.enabled = true;
      settings.email.brandedSendersInherited = true;
      expectPortalSettingsGetRequest(settings);

      expect(await resetButton()).toBeNull();
    });

    it('should hide the reset button when email.branded_senders is read-only', async () => {
      await init();
      const settings = overriddenSettings();
      settings.metadata.readonly.push('email.branded_senders');
      expectPortalSettingsGetRequest(settings);

      expect(await resetButton()).toBeNull();
    });

    it('should hide the reset button when the user lacks environment-settings update permission', async () => {
      await init([]);
      expectPortalSettingsGetRequest(overriddenSettings());

      expect(await resetButton()).toBeNull();
    });

    it('should hide the reset button when the inheritance flag is absent from the response', async () => {
      await init();
      const settings = overriddenSettings();
      delete settings.email.brandedSendersInherited;
      expectPortalSettingsGetRequest(settings);

      expect(await resetButton()).toBeNull();
    });

    it('should reset via the dedicated endpoint, not through save', async () => {
      await init();
      expectPortalSettingsGetRequest(overriddenSettings());

      await (await resetButton())!.click();

      // The reset endpoint is called; verify() (afterEach) fails if a /settings POST were issued instead.
      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings/email/branded-senders/reset`);
      expect(req.request.method).toEqual('POST');
    });

    it('should show a success snackbar, re-fetch, and re-display the inherited configuration with the badge on success', async () => {
      await init();
      expectPortalSettingsGetRequest(overriddenSettings());
      const snackBarSuccess = jest.spyOn(TestBed.inject(SnackBarService), 'success');

      await (await resetButton())!.click();

      const inheritedSettings = fakePortalSettings();
      inheritedSettings.email.enabled = true;
      inheritedSettings.email.brandedSenders = [{ domains: ['org.com'], from: 'noreply@org.com', subject: '[Org] %s' }];
      inheritedSettings.email.brandedSendersInherited = true;

      httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings/email/branded-senders/reset`).flush(inheritedSettings);
      // The service reloads the environment settings cache, then ngOnInit re-fetches the settings.
      httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/portal`).flush({});
      expectPortalSettingsGetRequest(inheritedSettings);

      expect(snackBarSuccess).toHaveBeenCalled();
      // Falls back to the org-inherited configuration: badge shown, reset button gone (now inherited).
      const badge = await loader.getHarnessOrNull(SpanHarness.with({ selector: '[data-testid="branded-senders-inherited-badge"]' }));
      expect(badge).not.toBeNull();
      expect(await resetButton()).toBeNull();
    });

    it('should show an error snackbar and not re-fetch when the reset fails', async () => {
      await init();
      expectPortalSettingsGetRequest(overriddenSettings());
      const snackBarError = jest.spyOn(TestBed.inject(SnackBarService), 'error');

      await (await resetButton())!.click();

      httpTestingController
        .expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings/email/branded-senders/reset`)
        .flush({ message: 'Boom' }, { status: 500, statusText: 'Server Error' });

      expect(snackBarError).toHaveBeenCalledWith('Boom');
      // No re-fetch on error — verify() in afterEach fails if a GET /settings or /portal were issued.
    });

    it('should confirm before resetting when the form has unsaved changes, then reset on confirm', async () => {
      await init();
      expectPortalSettingsGetRequest(overriddenSettings());

      // Unrelated unsaved edit makes the form dirty.
      const companyInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName=apikeyHeader' }));
      await companyInput.setValue('Unsaved edit');

      await (await resetButton())!.click();

      const confirmDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(GioConfirmDialogHarness);
      await confirmDialog.confirm();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings/email/branded-senders/reset`);
      expect(req.request.method).toEqual('POST');
    });

    it('should not reset when the unsaved-changes confirmation is cancelled', async () => {
      await init();
      expectPortalSettingsGetRequest(overriddenSettings());

      const companyInput = await loader.getHarness(MatInputHarness.with({ selector: '[formControlName=apikeyHeader' }));
      await companyInput.setValue('Unsaved edit');

      await (await resetButton())!.click();

      const confirmDialog = await TestbedHarnessEnvironment.documentRootLoader(fixture).getHarness(GioConfirmDialogHarness);
      await confirmDialog.cancel();

      httpTestingController.expectNone(`${CONSTANTS_TESTING.env.baseURL}/settings/email/branded-senders/reset`);
    });

    it('should still persist an empty override through save (not reset) when all configurations are removed and saved', async () => {
      await init();
      expectPortalSettingsGetRequest(overriddenSettings());

      const deleteButton = await loader.getHarness(MatButtonHarness.with({ selector: '[aria-label="Delete configuration"]' }));
      await deleteButton.click();

      const saveBar = await loader.getHarness(GioSaveBarHarness);
      await saveBar.clickSubmit();

      const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/settings`);
      expect(req.request.method).toEqual('POST');
      expect(req.request.body.email.brandedSenders).toEqual([]);
    });
  });

  function expectPortalSettingsGetRequest(portalSettings: PortalSettings) {
    httpTestingController
      .expectOne({
        method: 'GET',
        url: `${CONSTANTS_TESTING.env.baseURL}/settings`,
      })
      .flush(portalSettings);
  }
});
