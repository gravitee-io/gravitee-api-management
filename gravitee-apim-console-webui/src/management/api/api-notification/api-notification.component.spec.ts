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
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ActivatedRoute } from '@angular/router';
import { MatButtonHarness } from '@angular/material/button/testing';
import { GioConfirmDialogHarness } from '@gravitee/ui-particles-angular';
import { InteractivityChecker } from '@angular/cdk/a11y';

import { ApiNotificationComponent } from './api-notification.component';
import { ApiNotificationModule } from './api-notification.module';

import { NotificationAddDialogHarness, NotificationEditDialogHarness, NotificationListHarness } from '../../../components/notification';
import { CONSTANTS_TESTING, GioTestingModule } from '../../../shared/testing';
import { fakeNotifier } from '../../../entities/notification/notifier.fixture';
import { fakeNotificationSettings, fakePortalNotificationSettings } from '../../../entities/notification/notificationSettings.fixture';
import { SnackBarService } from '../../../services-ngx/snack-bar.service';
import { fakeHooks } from '../../../entities/notification/hooks.fixture';
import { GioPermissionService } from '../../../shared/components/gio-permission/gio-permission.service';
import { fakeGroup } from '../../../entities/group/group.fixture';
import { ApiV4, fakePagedResult } from '../../../entities/management-api-v2';
import { fakeUser } from '../../../entities/user/user.fixture';
import { NotificationSettings } from '../../../entities/notification/notificationSettings';

describe('ApiNotificationComponent', () => {
  const API_ID = 'an-api-id';
  const EMAIL_NOTIFICATION_ID = 'email-notification-id';
  const WEBHOOK_NOTIFICATION_ID = 'webhook-notification-id';
  const NOTIFIER_EMAIL_ID = 'default-email';
  const NOTIFIER_EMAIL_NAME = 'Default Mail Notifier';
  const NOTIFIER_WEBHOOK_ID = 'default-webhook';
  const NOTIFIER_WEBHOOK_NAME = 'Default Webhook Notifier';

  const PORTAL_NOTIFICATION = fakePortalNotificationSettings();
  const EMAIL_NOTIFICATION = fakeNotificationSettings({
    id: EMAIL_NOTIFICATION_ID,
    notifier: NOTIFIER_EMAIL_ID,
    referenceId: API_ID,
    name: 'Default Mail Notifications',
    hooks: ['APIKEY_EXPIRED', 'API_UPDATED'],
  });
  const WEBHOOK_NOTIFICATION = fakeNotificationSettings({
    id: WEBHOOK_NOTIFICATION_ID,
    notifier: NOTIFIER_WEBHOOK_ID,
    referenceId: API_ID,
    name: 'Default Webhook Notifications',
    hooks: ['APIKEY_EXPIRED', 'API_UPDATED'],
  });

  const fakeSnackBarService = {
    success: jest.fn(),
  };

  let fixture: ComponentFixture<ApiNotificationComponent>;
  let loader: HarnessLoader;
  let rootLoader: HarnessLoader;

  let httpTestingController: HttpTestingController;
  let permissionsService: GioPermissionService;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [NoopAnimationsModule, MatIconTestingModule, GioTestingModule, ApiNotificationModule],
      providers: [
        { provide: ActivatedRoute, useValue: { snapshot: { params: { apiId: API_ID } } } },
        { provide: SnackBarService, useValue: fakeSnackBarService },
      ],
    })
      .overrideProvider(InteractivityChecker, {
        useValue: {
          isFocusable: () => true, // This checks focus trap, set it to true to avoid the warning
          isTabbable: () => true,
        },
      })
      .compileComponents();

    permissionsService = TestBed.inject(GioPermissionService);

    initComponent();
  });

  function initComponent(
    permissions = ['api-notification-c', 'api-notification-d', 'api-notification-u'],
    checkUser = true,
    notifications = [PORTAL_NOTIFICATION, EMAIL_NOTIFICATION, WEBHOOK_NOTIFICATION],
  ) {
    permissionsService._setPermissions(permissions);
    fixture = TestBed.createComponent(ApiNotificationComponent);
    fixture.detectChanges();

    loader = TestbedHarnessEnvironment.loader(fixture);
    rootLoader = TestbedHarnessEnvironment.documentRootLoader(fixture);
    httpTestingController = TestBed.inject(HttpTestingController);

    expectAllRequest(checkUser, notifications);
  }

  afterEach(() => {
    httpTestingController.verify();
  });

  it('should display notifications', async () => {
    const table = await loader.getHarness(NotificationListHarness);
    expect(await table.rows()).toEqual([
      {
        name: PORTAL_NOTIFICATION.name,
        notifier: '',
        subscribedEvents: '0 events',
        actions: '',
      },
      {
        name: EMAIL_NOTIFICATION.name,
        notifier: NOTIFIER_EMAIL_NAME,
        subscribedEvents: '2 events',
        actions: '',
      },
      {
        name: WEBHOOK_NOTIFICATION.name,
        notifier: NOTIFIER_WEBHOOK_NAME,
        subscribedEvents: '2 events',
        actions: '',
      },
    ]);
  });

  describe('Add new notification', () => {
    it('should add new notification', async () => {
      const addButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid=add-notification]' }));
      await addButton.click();

      const dialog = await rootLoader.getHarness(NotificationAddDialogHarness);
      await dialog.fillForm('New Notification', NOTIFIER_WEBHOOK_NAME).then(() => dialog.confirm());

      const req = httpTestingController.expectOne({
        method: 'POST',
        url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings`,
      });
      expect(req.request.body).toEqual({
        name: 'New Notification',
        notifier: NOTIFIER_WEBHOOK_ID,
        referenceType: 'API',
        referenceId: API_ID,
        config_type: 'GENERIC',
        hooks: [],
      });
    });

    it('should display a success notification, refresh the list and open edit dialog', async () => {
      const addButton = await loader.getHarness(MatButtonHarness.with({ selector: '[data-testid=add-notification]' }));
      await addButton.click();

      const dialog = await rootLoader.getHarness(NotificationAddDialogHarness);
      await dialog.fillForm('New Notification', NOTIFIER_WEBHOOK_NAME).then(() => dialog.confirm());

      const req = httpTestingController.expectOne({
        method: 'POST',
        url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings`,
      });
      req.flush({ id: 'new-notification-id', ...req.request.body });
      expectNotificationSettingsRequest([PORTAL_NOTIFICATION, EMAIL_NOTIFICATION, WEBHOOK_NOTIFICATION, req.request.body]);

      // Check that the snackbar has been displayed
      expect(fakeSnackBarService.success).toHaveBeenCalledWith('Notification created successfully');

      // Check that the table has been refreshed
      const table = await loader.getHarness(NotificationListHarness);
      expect(await table.rows()).toEqual([
        {
          name: PORTAL_NOTIFICATION.name,
          notifier: '',
          subscribedEvents: '0 events',
          actions: '',
        },
        {
          name: EMAIL_NOTIFICATION.name,
          notifier: NOTIFIER_EMAIL_NAME,
          subscribedEvents: '2 events',
          actions: '',
        },
        {
          name: WEBHOOK_NOTIFICATION.name,
          notifier: NOTIFIER_WEBHOOK_NAME,
          subscribedEvents: '2 events',
          actions: '',
        },
        {
          name: 'New Notification',
          notifier: NOTIFIER_WEBHOOK_NAME,
          subscribedEvents: '0 events',
          actions: '',
        },
      ]);

      // Check the edit dialog has been opened
      expectHooksRequest();
      expect(await rootLoader.getHarness(NotificationEditDialogHarness)).not.toBeNull();
    });

    it('should not show Add button if the user is not allowed', async () => {
      initComponent([], false);

      const addButton = await loader.getHarnessOrNull(MatButtonHarness.with({ selector: '[data-testid=add-notification]' }));
      expect(addButton).toBeNull();
    });
  });

  describe('Delete a notification', () => {
    it('should delete notification', async () => {
      const table = await loader.getHarness(NotificationListHarness);
      await table.deleteRow(1);

      const confirmDialog = await rootLoader.getHarness(GioConfirmDialogHarness);
      await confirmDialog.confirm();

      httpTestingController.expectOne({
        method: 'DELETE',
        url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings/${EMAIL_NOTIFICATION_ID}`,
      });
    });

    it('should display a success notification and refresh the list', async () => {
      const table = await loader.getHarness(NotificationListHarness);
      await table.deleteRow(1);

      const confirmDialog = await rootLoader.getHarness(GioConfirmDialogHarness);
      await confirmDialog.confirm();

      httpTestingController
        .expectOne({
          method: 'DELETE',
          url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings/${EMAIL_NOTIFICATION_ID}`,
        })
        .flush([]);
      expectNotificationSettingsRequest([PORTAL_NOTIFICATION]);

      // Check that the snackbar has been displayed
      expect(fakeSnackBarService.success).toHaveBeenCalledWith('"Default Mail Notifications" has been deleted');

      // Check that the table has been refreshed
      expect(await table.rows()).toEqual([
        {
          name: 'Portal Notification',
          notifier: '',
          subscribedEvents: '0 events',
          actions: '',
        },
      ]);
    });

    it('should not show Delete button on Portal Notification row', async () => {
      const table = await loader.getHarness(NotificationListHarness);
      const addButton = await table.getDeleteButton(0);
      expect(addButton).toBeNull();
    });

    it('should not show Delete button if the user is not allowed', async () => {
      initComponent([], false);

      const table = await loader.getHarness(NotificationListHarness);
      const addButton = await table.getDeleteButton(1);
      expect(addButton).toBeNull();
    });
  });

  describe('Edit a notification', () => {
    describe('using Portal', () => {
      it('should open edit modal', async () => {
        const table = await loader.getHarness(NotificationListHarness);
        await table.editRow(0);

        expectHooksRequest();
        expectNotificationSettingsRequest([PORTAL_NOTIFICATION]);

        const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);

        // Notifier config is not available
        const notifierConfigInput = await dialog.getNotifierConfigInput();
        expect(notifierConfigInput).toBeNull();

        // UseSystemProxy is not available
        const useSystemProxyToggle = await dialog.getUseSystemProxyToggle();
        expect(useSystemProxyToggle).toBeNull();

        // Selected Hooks are checked
        const hooks = await dialog.getAllHooks();
        expect(hooks).toEqual(
          expect.arrayContaining([
            { name: 'APIKEY_EXPIRED', checked: false },
            { name: 'API_UPDATED', checked: false },
            { name: 'APIKEY_REVOKED', checked: false },
            { name: 'API_STARTED', checked: false },
            { name: 'API_STOPPED', checked: false },
          ]),
        );
      });

      it('should edit the notification', async () => {
        const table = await loader.getHarness(NotificationListHarness);
        await table.editRow(0);

        expectHooksRequest();
        expectNotificationSettingsRequest([PORTAL_NOTIFICATION]);

        const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);
        await dialog.getHookCheckbox('APIKEY_EXPIRED').then((checkbox) => checkbox.uncheck());
        await dialog.getHookCheckbox('API_UPDATED').then((checkbox) => checkbox.uncheck());
        await dialog.getHookCheckbox('API_STARTED').then((checkbox) => checkbox.check());
        await dialog.save();

        const req = httpTestingController.expectOne({
          method: 'PUT',
          url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings/`,
        });
        expect(req.request.body).toEqual({
          ...PORTAL_NOTIFICATION,
          hooks: ['API_STARTED'],
        });
      });

      it('should not show Edit button if the user is not allowed', async () => {
        initComponent([], false);

        const table = await loader.getHarness(NotificationListHarness);

        // Portal Notification
        expect(await table.getEditButton(0)).toBeNull();

        // Other Notification
        expect(await table.getEditButton(1)).toBeNull();
      });
    });

    describe('using Email Notifier', () => {
      it('should open edit modal', async () => {
        const table = await loader.getHarness(NotificationListHarness);
        await table.editRow(1);

        expectHooksRequest();
        expectNotificationSettingsRequest([EMAIL_NOTIFICATION]);

        const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);

        // Notifier config is available
        const notifierConfigInput = await dialog.getNotifierConfigInput();
        expect(notifierConfigInput).not.toBeNull();

        // UseSystemProxy is not available
        const useSystemProxyToggle = await dialog.getUseSystemProxyToggle();
        expect(useSystemProxyToggle).toBeNull();

        // Selected Hooks are checked
        const hooks = await dialog.getAllHooks();
        expect(hooks).toEqual(
          expect.arrayContaining([
            { name: 'APIKEY_EXPIRED', checked: true },
            { name: 'API_UPDATED', checked: true },
            { name: 'APIKEY_REVOKED', checked: false },
            { name: 'API_STARTED', checked: false },
            { name: 'API_STOPPED', checked: false },
          ]),
        );
      });

      it('should edit the notification', async () => {
        const table = await loader.getHarness(NotificationListHarness);
        await table.editRow(1);

        expectHooksRequest();
        expectNotificationSettingsRequest([EMAIL_NOTIFICATION]);

        const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);
        await dialog.fillConfig('new-config');
        await dialog.getHookCheckbox('APIKEY_EXPIRED').then((checkbox) => checkbox.toggle());
        await dialog.getHookCheckbox('API_STOPPED').then((checkbox) => checkbox.check());
        await dialog.save();

        const req = httpTestingController.expectOne({
          method: 'PUT',
          url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings/${EMAIL_NOTIFICATION_ID}`,
        });
        expect(req.request.body).toEqual({
          ...EMAIL_NOTIFICATION,
          config: 'new-config',
          useSystemProxy: false,
          hooks: ['API_UPDATED', 'API_STOPPED'],
        });
      });
    });

    describe('using Webhook Notifier', () => {
      it('should open edit modal', async () => {
        const table = await loader.getHarness(NotificationListHarness);
        await table.editRow(2);

        expectHooksRequest();
        expectNotificationSettingsRequest([WEBHOOK_NOTIFICATION]);

        const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);

        // Notifier config is available
        const notifierConfigInput = await dialog.getNotifierConfigInput();
        expect(notifierConfigInput).not.toBeNull();

        // UseSystemProxy is available
        const useSystemProxyToggle = await dialog.getUseSystemProxyToggle();
        expect(useSystemProxyToggle).not.toBeNull();

        // Selected Hooks are checked
        const hooks = await dialog.getAllHooks();
        expect(hooks).toEqual(
          expect.arrayContaining([
            { name: 'APIKEY_EXPIRED', checked: true },
            { name: 'API_UPDATED', checked: true },
            { name: 'APIKEY_REVOKED', checked: false },
            { name: 'API_STARTED', checked: false },
            { name: 'API_STOPPED', checked: false },
          ]),
        );
      });

      it('should edit the notification', async () => {
        const table = await loader.getHarness(NotificationListHarness);
        await table.editRow(2);

        expectHooksRequest();
        expectNotificationSettingsRequest([WEBHOOK_NOTIFICATION]);

        const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);
        await dialog.fillConfig('new-config');
        await dialog.toggleUseSystemProxy();
        await dialog.getHookCheckbox('API_UPDATED').then((checkbox) => checkbox.uncheck());
        await dialog.getHookCheckbox('APIKEY_REVOKED').then((checkbox) => checkbox.check());
        await dialog.save();

        const req = httpTestingController.expectOne({
          method: 'PUT',
          url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings/${WEBHOOK_NOTIFICATION_ID}`,
        });
        expect(req.request.body).toEqual({
          ...WEBHOOK_NOTIFICATION,
          config: 'new-config',
          useSystemProxy: true,
          hooks: ['APIKEY_EXPIRED', 'APIKEY_REVOKED'],
        });
      });
    });

    it.each([
      {
        index: 0,
        id: '',
      },
      {
        index: 1,
        id: EMAIL_NOTIFICATION_ID,
      },
      {
        index: 2,
        id: WEBHOOK_NOTIFICATION_ID,
      },
    ])('should display a success notification and refresh the list', async ({ index, id }) => {
      const table = await loader.getHarness(NotificationListHarness);
      await table.editRow(index);

      expectHooksRequest();
      expectNotificationSettingsRequest([PORTAL_NOTIFICATION, EMAIL_NOTIFICATION, WEBHOOK_NOTIFICATION]);

      const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);
      await dialog.getHookCheckbox('APIKEY_EXPIRED').then((checkbox) => checkbox.uncheck());
      await dialog.save();

      httpTestingController
        .expectOne({
          method: 'PUT',
          url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings/${id}`,
        })
        .flush([]);

      // Refresh the list
      expectNotificationSettingsRequest([PORTAL_NOTIFICATION]);

      // Check that the snackbar has been displayed
      expect(fakeSnackBarService.success).toHaveBeenCalledWith('Notification saved successfully');

      // Check that the table has been refreshed
      expect(await table.rows()).toEqual([
        {
          name: 'Portal Notification',
          notifier: '',
          subscribedEvents: '0 events',
          actions: '',
        },
      ]);
    });
  });

  function expectAllRequest(checkUser: boolean, notifications: NotificationSettings[]) {
    expectNotificationSettingsRequest(notifications);
    expectPrimaryOwnerRequest();
    expectApiRequest();
    expectGroupsRequest();
    expectNotifiersRequest();
    if (checkUser) {
      expectUserRequest();
    }
  }

  describe('Events inherited from a group', () => {
    it.each([
      { case: 'only group events', hooks: [], groupHooks: ['API_STARTED', 'API_UPDATED'] },
      { case: 'an event that is both own and from a group', hooks: ['API_STARTED'], groupHooks: ['API_STARTED', 'API_UPDATED'] },
    ])('should count each subscribed event once with $case', async ({ hooks, groupHooks }) => {
      initComponent(['api-notification-u'], false, [fakePortalNotificationSettings({ hooks, groupHooks })]);

      const table = await loader.getHarness(NotificationListHarness);

      expect((await table.rows()).map((row) => row.subscribedEvents)).toEqual(['2 events']);
    });

    it.each([
      { case: 'not copy a group event into the user subscription', hooks: [], expected: ['API_STARTED'] },
      {
        case: 'keep an event the user subscribed that a group also grants',
        hooks: ['API_UPDATED'],
        expected: ['API_STARTED', 'API_UPDATED'],
      },
    ])('should $case on save', async ({ hooks, expected }) => {
      const notification = fakePortalNotificationSettings({ hooks, groupHooks: ['API_UPDATED'] });
      const table = await loader.getHarness(NotificationListHarness);
      await table.editRow(0);
      expectHooksRequest();
      expectNotificationSettingsRequest([notification]);

      const dialog = await rootLoader.getHarness(NotificationEditDialogHarness);
      await dialog.getHookCheckbox('API_STARTED').then((checkbox) => checkbox.check());
      await dialog.save();

      const req = httpTestingController.expectOne({
        method: 'PUT',
        url: `${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings/`,
      });
      expect(req.request.body.hooks).toEqual(expected);
    });
  });

  function expectHooksRequest(
    response = [
      fakeHooks({ id: 'APIKEY_EXPIRED', label: 'API-Key expired', category: 'API KEY' }),
      fakeHooks({ id: 'APIKEY_REVOKED', label: 'API-Key revoked', category: 'API KEY' }),
      fakeHooks({ id: 'API_STARTED', label: 'API Started', category: 'LIFECYCLE' }),
      fakeHooks({ id: 'API_UPDATED', label: 'API Updated', category: 'LIFECYCLE' }),
      fakeHooks({ id: 'API_STOPPED', label: 'API Stopped', category: 'LIFECYCLE' }),
    ],
  ) {
    const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/apis/hooks`);
    if (!req.cancelled) req.flush(response);
  }

  function expectNotificationSettingsRequest(response = [PORTAL_NOTIFICATION, EMAIL_NOTIFICATION, WEBHOOK_NOTIFICATION]) {
    const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notificationsettings`);
    if (!req.cancelled) req.flush(response);
  }

  function expectGroupsRequest(response = fakeGroup()) {
    const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.v2BaseURL}/groups?page=1&perPage=9999`);
    if (!req.cancelled) req.flush(fakePagedResult([response]));
  }
  function expectApiRequest(response = fakeGroup()) {
    const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}`);
    const api: ApiV4 = {
      apiVersion: '1.0',
      definitionVersion: 'V4',
      name: 'fake API',
      originContext: { origin: 'MANAGEMENT' },
      type: 'PROXY',
      id: `${API_ID}`,
      groups: [response.id],
    };

    if (!req.cancelled) req.flush(api);
  }

  function expectPrimaryOwnerRequest(response = `${API_ID}-po`) {
    const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.v2BaseURL}/apis/${API_ID}/primaryowner`);
    if (!req.cancelled) req.flush(response);
  }

  function expectNotifiersRequest() {
    const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.env.baseURL}/apis/${API_ID}/notifiers`);
    req.flush([
      fakeNotifier({ id: NOTIFIER_EMAIL_ID, type: 'EMAIL', name: NOTIFIER_EMAIL_NAME }),
      fakeNotifier({ id: NOTIFIER_WEBHOOK_ID, type: 'WEBHOOK', name: NOTIFIER_WEBHOOK_NAME }),
    ]);
  }

  function expectUserRequest(response = `${API_ID}-po`) {
    const req = httpTestingController.expectOne(`${CONSTANTS_TESTING.org.baseURL}/user`);
    req.flush(fakeUser({ id: response }));
  }
});
