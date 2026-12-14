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
import { HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { PortalSettingsService } from './portal-settings.service';

import { CONSTANTS_TESTING, GioTestingModule } from '../shared/testing';
import { fakePortalSettings } from '../entities/portal/portalSettings.fixture';

describe('PortalSettingsService', () => {
  let httpTestingController: HttpTestingController;
  let portalSettingsService: PortalSettingsService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [GioTestingModule],
    });

    httpTestingController = TestBed.inject(HttpTestingController);
    portalSettingsService = TestBed.inject<PortalSettingsService>(PortalSettingsService);
  });

  describe('get', () => {
    it('should call the API', done => {
      const portalSettingsToGet = fakePortalSettings();

      portalSettingsService.get().subscribe(portalSettings => {
        expect(portalSettings).toMatchObject(portalSettingsToGet);
        done();
      });

      httpTestingController.expectOne({ method: 'GET', url: `${CONSTANTS_TESTING.env.baseURL}/settings` }).flush(portalSettingsToGet);
    });
  });

  describe('save', () => {
    it('should call the API', done => {
      const portalSettingsToSave = fakePortalSettings();

      portalSettingsService.save(portalSettingsToSave).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({ method: 'POST', url: `${CONSTANTS_TESTING.env.baseURL}/settings` });
      expect(req.request.body).toEqual(portalSettingsToSave);

      req.flush(null);
      httpTestingController.expectOne({ method: 'GET', url: `${CONSTANTS_TESTING.env.baseURL}/portal` }).flush({});
    });
  });

  it.each([true, false, null])('omits unedited root preference %p from both save paths', value => {
    const settings = fakePortalSettings({ portalNextDefaultAtRoot: value, portalNextDefaultAtRootInherited: value === null });
    portalSettingsService.save(settings).subscribe();
    portalSettingsService.saveByEnvironmentId('TEST', settings).subscribe();
    for (const url of [`${CONSTANTS_TESTING.env.baseURL}/settings`, `${CONSTANTS_TESTING.org.baseURL}/environments/TEST/settings`]) {
      const req = httpTestingController.expectOne({ method: 'POST', url });
      expect(req.request.body).not.toHaveProperty('portalNextDefaultAtRoot');
      expect(req.request.body).not.toHaveProperty('portalNextDefaultAtRootInherited');
      expect(req.request.body.portalNext).toEqual(settings.portalNext);
    }
    expect(settings.portalNextDefaultAtRoot).toBe(value);
  });

  it.each([200, 500])('preserves the reset response when the environment refresh returns %i', status => {
    const refreshed = fakePortalSettings({ portalNextDefaultAtRootInherited: true });
    const result = jest.fn();
    portalSettingsService.resetPortalNextDefaultAtRoot().subscribe(result);

    const base = CONSTANTS_TESTING.env.baseURL;
    httpTestingController.expectOne({ method: 'POST', url: `${base}/settings/portal-next/default-at-root/reset` }).flush(refreshed);
    const refresh = httpTestingController.expectOne({ method: 'GET', url: `${base}/portal` });
    refresh.flush({}, { status, statusText: status === 200 ? 'OK' : 'Server error' });

    expect(result).toHaveBeenCalledTimes(1);
    expect(result).toHaveBeenCalledWith({ settings: refreshed, environmentRefreshed: status === 200 });
    httpTestingController.verify();
  });

  describe('resetBrandedSenders', () => {
    it('should POST to the reset endpoint with an empty body and return the refreshed settings', done => {
      const refreshed = fakePortalSettings();

      portalSettingsService.resetBrandedSenders().subscribe(settings => {
        expect(settings).toMatchObject(refreshed);
        done();
      });

      const req = httpTestingController.expectOne({
        method: 'POST',
        url: `${CONSTANTS_TESTING.env.baseURL}/settings/email/branded-senders/reset`,
      });
      expect(req.request.body).toBeNull();

      req.flush(refreshed);
      httpTestingController.expectOne({ method: 'GET', url: `${CONSTANTS_TESTING.env.baseURL}/portal` }).flush({});
    });
  });

  afterEach(() => {
    httpTestingController.verify();
  });
});
