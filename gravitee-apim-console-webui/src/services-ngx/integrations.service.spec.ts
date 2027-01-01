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

import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';

import { IntegrationsService } from './integrations.service';

import { CONSTANTS_TESTING, GioTestingModule } from '../shared/testing';
import { CreateIntegrationPayload, Integration } from '../management/integrations/integrations.model';

describe('IntegrationsService', () => {
  const url = `${CONSTANTS_TESTING.env.v2BaseURL}/integrations`;
  let service: IntegrationsService;
  let httpTestingController: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [GioTestingModule],
    });
    service = TestBed.inject(IntegrationsService);

    httpTestingController = TestBed.inject(HttpTestingController);
    service = TestBed.inject<IntegrationsService>(IntegrationsService);
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  describe('get integrations', () => {
    it('should call API', () => {
      const fakeData: Integration[] = null;

      service.getIntegrations(1, 10).subscribe(res => {
        expect(res).toMatchObject(fakeData);
      });

      httpTestingController.expectOne({ method: 'GET', url: url + '?page=1&perPage=10' }).flush(fakeData);
    });
  });

  describe('get integration health', () => {
    it('should call API', done => {
      const health = { federatedMtlsSubscriptions: 2 };

      service.getIntegrationHealth('int').subscribe(res => {
        expect(res).toEqual(health);
        done();
      });

      httpTestingController.expectOne({ method: 'GET', url: url + '/int/health' }).flush(health);
    });
  });

  describe('delete federated APIs', () => {
    it.each<any | jest.DoneCallback>([
      [false, false, ''],
      [true, false, '?acknowledged=true'],
      [false, true, '?closeInGraviteeOnly=true'],
      [true, true, '?acknowledged=true&closeInGraviteeOnly=true'],
    ])('should call API with acknowledged %s, in Gravitee only %s', (acknowledged, inGraviteeOnly, query, done: jest.DoneCallback) => {
      const response = { deleted: 1, skipped: 0, errors: 0 };
      service.deleteFederatedAPIs('int', acknowledged, inGraviteeOnly).subscribe(res => {
        expect(res).toEqual(response);
        done();
      });

      httpTestingController.expectOne({ method: 'DELETE', url: `${url}/int/apis${query}` }).flush(response);
    });
  });

  describe('release a reserved CN', () => {
    it.each([true, false])('should call API with acknowledged %s', (acknowledged, done: jest.DoneCallback) => {
      const response = { released: acknowledged, commonName: 'cn' };
      service.releaseCnReservation('int', 'cn', acknowledged).subscribe(res => {
        expect(res).toEqual(response);
        done();
      });

      const req = httpTestingController.expectOne({ method: 'POST', url: url + '/int/cn-reservations/_release' });
      expect(req.request.body).toEqual({ commonName: 'cn', acknowledged });
      req.flush(response);
    });
  });

  it('should dismiss a watched access', done => {
    service.dismissWatchedAccess('int', 'sub').subscribe(() => done());

    const req = httpTestingController.expectOne({ method: 'POST', url: url + '/int/watched-accesses/sub/_dismiss' });
    expect(req.request.body).toBeNull();
    req.flush(null);
  });

  describe('self-hosted brokers', () => {
    it('should declare a broker', done => {
      const response = { messagingServiceId: 'ms/1', acceptance: 'ok' };
      service.declareSelfHostedBroker('int', 'ms/1', 'ok').subscribe(res => {
        expect(res).toEqual(response);
        done();
      });

      const req = httpTestingController.expectOne({ method: 'PUT', url: url + '/int/self-hosted-brokers/ms%2F1' });
      expect(req.request.body).toEqual({ acceptance: 'ok' });
      req.flush(response);
    });

    it('should withdraw a declaration', done => {
      service.withdrawSelfHostedBroker('int', 'ms/1').subscribe(() => done());

      httpTestingController.expectOne({ method: 'DELETE', url: url + '/int/self-hosted-brokers/ms%2F1' }).flush(null);
    });
  });

  describe('create', () => {
    it('should call API', done => {
      const fakeData: CreateIntegrationPayload = {
        name: 'test_name',
        description: 'test_description',
        provider: 'test_provider',
      };

      service.createIntegration(fakeData).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({ method: 'POST', url: url });
      req.flush(null);
      expect(req.request.body).toEqual(fakeData);
    });
  });
});
