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
import { fakeAsync, TestBed, tick } from '@angular/core/testing';
import { last, take } from 'rxjs/operators';

import { ApiV2Service } from './api-v2.service';

import { CONSTANTS_TESTING, GioTestingModule } from '../shared/testing';
import {
  Api,
  ApiTransferOwnership,
  DuplicateApiOptions,
  fakeApiV4,
  fakeBaseApplication,
  fakeCreateApiV4,
  fakeUpdateApiV4,
} from '../entities/management-api-v2';
import { PathToVerify } from '../entities/management-api-v2/api/verifyApiPath';

describe('ApiV2Service', () => {
  let httpTestingController: HttpTestingController;
  let apiV2Service: ApiV2Service;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [GioTestingModule],
    });

    httpTestingController = TestBed.inject(HttpTestingController);
    apiV2Service = TestBed.inject<ApiV2Service>(ApiV2Service);
  });

  afterEach(() => {
    httpTestingController.verify();
  });

  describe('create', () => {
    it('should call the API', done => {
      const newApi = fakeCreateApiV4();

      apiV2Service.create(newApi).subscribe(api => {
        expect(api.name).toEqual(newApi.name);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis`,
        method: 'POST',
      });

      req.flush(fakeCreateApiV4());
    });
  });

  describe('get', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.get(fakeApi.id).subscribe(api => {
        expect(api.name).toEqual(fakeApi.name);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`,
        method: 'GET',
      });

      req.flush(fakeApiV4());
    });
  });

  describe('update', () => {
    it('should call the API', done => {
      const apiId = 'apiId';
      const fakeApi = fakeApiV4();
      const fakeUpdateApi = fakeUpdateApiV4();

      apiV2Service.update(apiId, fakeUpdateApi).subscribe(api => {
        expect(api.name).toEqual(fakeApi.name);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}`,
        method: 'PUT',
      });
      expect(req.request.body).toEqual(fakeUpdateApi);

      req.flush(fakeApiV4());
    });
  });

  describe('delete', () => {
    it('should call the API', done => {
      const apiId = 'apiId';
      apiV2Service.delete(apiId).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}`,
        method: 'DELETE',
      });
      req.flush(null);
    });
    it.each<any | jest.DoneCallback>([
      [false, '?acknowledged=true'],
      [true, '?closePlans=true&acknowledged=true'],
    ])('should send the acknowledgement with closePlans %s', (closePlans, query, done: jest.DoneCallback) => {
      apiV2Service.delete('apiId', closePlans, true).subscribe(outcome => {
        expect(outcome).toEqual({ accessRequestsToRemove: [{ subscriptionId: 'sub' }] });
        done();
      });

      httpTestingController
        .expectOne({ url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/apiId${query}`, method: 'DELETE' })
        .flush({ accessRequestsToRemove: [{ subscriptionId: 'sub' }] });
    });
    it('should add a parameter to close plans', done => {
      const apiId = 'apiId';
      apiV2Service.delete(apiId, true).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}?closePlans=true`,
        method: 'DELETE',
      });
      req.flush(null);
    });
  });

  describe('start', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.start(fakeApi.id).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}/_start`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({});
      req.flush(fakeApi);
    });
  });

  describe('stop', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.stop(fakeApi.id).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}/_stop`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({});
      req.flush(fakeApi);
    });
  });

  describe('detach', () => {
    it('should call the API and refresh the last api fetch', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.get(fakeApi.id).subscribe();
      httpTestingController.expectOne({ url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`, method: 'GET' }).flush(fakeApi);

      apiV2Service.detach(fakeApi.id).subscribe(() => {
        done();
      });

      const detachReq = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}/_detach`,
        method: 'POST',
      });
      detachReq.flush(null);

      const refreshReq = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`,
        method: 'GET',
      });
      refreshReq.flush({ ...fakeApi, originContext: { origin: 'MANAGEMENT' } });
    });
  });

  describe('deploy', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.deploy(fakeApi.id, 'Deployment label').subscribe({
        error: err => {
          done.fail(err);
        },
        complete: () => {
          done();
        },
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}/deployments`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({
        deploymentLabel: 'Deployment label',
      });
      req.flush(fakeApi);
    });
  });

  describe('duplicate', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      const options: DuplicateApiOptions = { contextPath: '/duplicate', filteredFields: [] };

      apiV2Service.duplicate(fakeApi.id, options).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}/_duplicate`,
        method: 'POST',
      });

      expect(req.request.body).toEqual(options);
      req.flush(fakeApi);
    });
  });

  describe('export', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.export(fakeApi.id).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}/_export/definition`,
        method: 'GET',
      });

      const fakeBlob = new Blob([]);
      fakeBlob.text = async () => JSON.stringify(fakeApi);

      req.flush(fakeBlob);
    });
  });

  describe('import', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.import(fakeApi.id).subscribe(api => {
        expect(api).toEqual(fakeApi);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_import/definition`,
        method: 'POST',
      });

      req.flush(fakeApi);
    });
  });

  describe('importFromUrl', () => {
    it('should POST the URL as text/plain to the definition-url endpoint', done => {
      const fakeApi = fakeApiV4();
      const definitionUrl = 'https://cdn.example/def.json';

      apiV2Service.importFromUrl(definitionUrl).subscribe(api => {
        expect(api).toEqual(fakeApi);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_import/definition-url`,
        method: 'POST',
      });
      expect(req.request.body).toBe(definitionUrl);
      expect(req.request.headers.get('Content-Type')).toBe('text/plain');

      req.flush(fakeApi);
    });
  });

  describe('updateFromUrl', () => {
    it('should PUT the URL as text/plain to the per-api definition-url endpoint', done => {
      const fakeApi = fakeApiV4();
      const apiId = 'existing-api';
      const definitionUrl = 'https://cdn.example/def.json';

      apiV2Service.updateFromUrl(apiId, definitionUrl).subscribe(api => {
        expect(api).toEqual(fakeApi);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_import/definition-url`,
        method: 'PUT',
      });
      expect(req.request.body).toBe(definitionUrl);
      expect(req.request.headers.get('Content-Type')).toBe('text/plain');

      req.flush(fakeApi);
    });
  });

  describe('search', () => {
    it('should call the API', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.search({ ids: [fakeApi.id] }).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search?page=1&perPage=10`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({
        ids: [fakeApi.id],
      });
      req.flush({
        data: [fakeApi],
      });
    });

    it('should pass expands query param', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.search({ ids: [fakeApi.id] }, undefined, 1, 10, true, ['deploymentState']).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search?page=1&perPage=10&expands=deploymentState`,
        method: 'POST',
      });

      req.flush({
        data: [fakeApi],
      });
    });

    it('should not get manage only APIs', done => {
      const fakeApi = fakeApiV4();

      apiV2Service.search({ ids: [fakeApi.id] }, null, 1, 9999, false).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search?page=1&perPage=9999&manageOnly=false`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({
        ids: [fakeApi.id],
      });
      req.flush({
        data: [fakeApi],
      });
    });
  });

  describe('resolveNameById', () => {
    it('should resolve API name from API id', done => {
      const apiId = 'api-id';

      apiV2Service.resolveNameById(apiId).subscribe(apiName => {
        expect(apiName).toEqual('Echo API');
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search?page=1&perPage=1&manageOnly=false`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({ ids: [apiId] });
      req.flush({
        data: [fakeApiV4({ id: apiId, name: 'Echo API' })],
      });
    });

    it('should fall back to API id when API name cannot be resolved', done => {
      const apiId = 'api-id';

      apiV2Service.resolveNameById(apiId).subscribe(apiName => {
        expect(apiName).toEqual(apiId);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search?page=1&perPage=1&manageOnly=false`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({ ids: [apiId] });
      req.flush({ data: [] });
    });

    it('should fall back to API id when API lookup fails', done => {
      const apiId = 'api-id';

      apiV2Service.resolveNameById(apiId).subscribe(apiName => {
        expect(apiName).toEqual(apiId);
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_search?page=1&perPage=1&manageOnly=false`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({ ids: [apiId] });
      req.flush({ message: 'API lookup failed' }, { status: 500, statusText: 'Internal Server Error' });
    });
  });

  describe('getAll', () => {
    it('should fetch all APIs from the default environment', fakeAsync(() => {
      const apiOne = fakeApiV4({ id: 'api-1' });
      const responses: Api[][] = [];

      apiV2Service.getAll().subscribe(apis => responses.push(apis));

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=1&perPage=200`,
        method: 'GET',
      });
      req.flush({
        data: [apiOne],
        pagination: { page: 1, pageCount: 1 },
      });

      tick();

      expect(responses).toEqual([[apiOne]]);
    }));

    it('should fetch all APIs for a specific environment', fakeAsync(() => {
      const environmentId = 'ENV_ID';
      const apiOne = fakeApiV4({ id: 'api-1' });
      const responses: Api[][] = [];

      apiV2Service.getAll({ environmentId }).subscribe(apis => responses.push(apis));

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.v2BaseURL}/environments/${environmentId}/apis?page=1&perPage=200`,
        method: 'GET',
      });
      req.flush({
        data: [apiOne],
        pagination: { page: 1, pageCount: 1 },
      });

      tick();

      expect(responses).toEqual([[apiOne]]);
    }));

    it('should fetch additional pages with delay and accumulate results', fakeAsync(() => {
      const apiOne = fakeApiV4({ id: 'api-1' });
      const apiTwo = fakeApiV4({ id: 'api-2' });
      const responses: Api[][] = [];

      apiV2Service.getAll().subscribe(apis => responses.push(apis));

      const req1 = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=1&perPage=200`,
        method: 'GET',
      });
      req1.flush({
        data: [apiOne],
        pagination: { page: 1, pageCount: 2 },
      });

      tick(300);

      const req2 = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=2&perPage=200`,
        method: 'GET',
      });
      req2.flush({
        data: [apiTwo],
        pagination: { page: 2, pageCount: 2 },
      });

      tick();

      expect(responses).toEqual([[apiOne], [apiOne, apiTwo]]);
    }));

    it('should handle missing pagination and data', fakeAsync(() => {
      const responses: Api[][] = [];

      apiV2Service.getAll().subscribe(apis => responses.push(apis));

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=1&perPage=200`,
        method: 'GET',
      });
      req.flush({});

      tick();

      expect(responses).toEqual([[]]);
    }));

    it('should fetch additional pages for a specific environment', fakeAsync(() => {
      const environmentId = 'ENV_ID';
      const apiOne = fakeApiV4({ id: 'api-1' });
      const apiTwo = fakeApiV4({ id: 'api-2' });
      let finalResult: Api[] | undefined;

      apiV2Service
        .getAll({ environmentId })
        .pipe(last())
        .subscribe(apis => (finalResult = apis));

      const req1 = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.v2BaseURL}/environments/${environmentId}/apis?page=1&perPage=200`,
        method: 'GET',
      });
      expect(req1.request.params.get('page')).toEqual('1');
      expect(req1.request.params.get('perPage')).toEqual('200');
      req1.flush({
        data: [apiOne],
        pagination: { page: 1, pageCount: 2 },
      });

      tick(300);

      const req2 = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.v2BaseURL}/environments/${environmentId}/apis?page=2&perPage=200`,
        method: 'GET',
      });
      expect(req2.request.params.get('page')).toEqual('2');
      expect(req2.request.params.get('perPage')).toEqual('200');
      req2.flush({
        data: [apiTwo],
        pagination: { page: 2, pageCount: 2 },
      });

      tick();

      expect(finalResult).toEqual([apiOne, apiTwo]);
    }));

    it('should fetch all pages when response spans three pages', fakeAsync(() => {
      const apiOne = fakeApiV4({ id: 'api-1' });
      const apiTwo = fakeApiV4({ id: 'api-2' });
      const apiThree = fakeApiV4({ id: 'api-3' });
      const responses: Api[][] = [];

      apiV2Service.getAll().subscribe(apis => responses.push(apis));

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=1&perPage=200`,
          method: 'GET',
        })
        .flush({
          data: [apiOne],
          pagination: { page: 1, pageCount: 3 },
        });

      tick(300);

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=2&perPage=200`,
          method: 'GET',
        })
        .flush({
          data: [apiTwo],
          pagination: { page: 2, pageCount: 3 },
        });

      tick(300);

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=3&perPage=200`,
          method: 'GET',
        })
        .flush({
          data: [apiThree],
          pagination: { page: 3, pageCount: 3 },
        });

      tick();

      expect(responses).toEqual([[apiOne], [apiOne, apiTwo], [apiOne, apiTwo, apiThree]]);
    }));

    it('should treat missing data on a paginated page as an empty list', fakeAsync(() => {
      const apiOne = fakeApiV4({ id: 'api-1' });
      let finalResult: Api[] | undefined;

      apiV2Service
        .getAll()
        .pipe(last())
        .subscribe(apis => (finalResult = apis));

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=1&perPage=200`,
          method: 'GET',
        })
        .flush({
          data: [apiOne],
          pagination: { page: 1, pageCount: 2 },
        });

      tick(300);

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis?page=2&perPage=200`,
          method: 'GET',
        })
        .flush({
          pagination: { page: 2, pageCount: 2 },
        });

      tick();

      expect(finalResult).toEqual([apiOne]);
    }));
  });

  describe('picture', () => {
    it('should update', done => {
      const apiId = 'apiId';

      apiV2Service.updatePicture(apiId, 'newPicture').subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/picture`,
        method: 'PUT',
      });

      expect(req.request.body).toEqual('newPicture');
      req.flush(null);
    });

    it('should delete', done => {
      const apiId = 'apiId';

      apiV2Service.deletePicture(apiId).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/picture`,
        method: 'DELETE',
      });

      req.flush(null);
    });
  });

  describe('background', () => {
    it('should update', done => {
      const apiId = 'apiId';

      apiV2Service.updateBackground(apiId, 'newBackground').subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/background`,
        method: 'PUT',
      });

      expect(req.request.body).toEqual('newBackground');
      req.flush(null);
    });

    it('should delete', done => {
      const apiId = 'apiId';

      apiV2Service.deleteBackground(apiId).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/background`,
        method: 'DELETE',
      });

      req.flush(null);
    });
  });

  describe('subscribers', () => {
    it('should call the API', done => {
      const apiId = 'apiId';

      apiV2Service.getSubscribers(apiId, 'my-app').subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/subscribers?page=1&perPage=10&name=my-app`,
        method: 'GET',
      });

      req.flush([fakeBaseApplication()]);
    });
  });

  describe('getApiProductsForApi', () => {
    it('should call the API and return data wrapper', done => {
      const apiId = 'apiId';
      const apiProductsResponse = { data: [{ id: 'apip1' }] };

      apiV2Service.getApiProductsForApi(apiId).subscribe(response => {
        expect(response).toEqual(apiProductsResponse);
        done();
      });

      const req = httpTestingController.expectOne(
        r => r.url.startsWith(`${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/api-products`) && r.method === 'GET',
      );

      expect(req.request.params.get('page')).toBe('1');
      expect(req.request.params.get('perPage')).toBe('500');
      req.flush(apiProductsResponse);
    });
  });

  describe('transfer ownership', () => {
    it('should call the API', done => {
      const apiId = 'apiId';

      const transferOwnership: ApiTransferOwnership = {
        userId: 'user',
        userReference: 'userRef',
        userType: 'USER',
        poRole: 'role',
      };

      apiV2Service.transferOwnership(apiId, transferOwnership).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_transfer-ownership`,
        method: 'POST',
      });

      expect(req.request.body).toEqual(transferOwnership);
      req.flush(null);
    });
  });

  describe('verify API path', () => {
    it('should call the API', done => {
      const apiId = 'apiId';
      const paths: PathToVerify[] = [{ path: 'path', host: 'host' }];

      apiV2Service.verifyPath(apiId, paths).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_verify/paths`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({ apiId, paths });
      req.flush(null);
    });
  });

  describe('verify API hosts', () => {
    it('should call the API', done => {
      const apiId = 'apiId';
      const hosts = ['host1', 'host2'];
      const listenerType = 'TCP';

      apiV2Service.verifyHosts(apiId, listenerType, hosts).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_verify/hosts`,
        method: 'POST',
      });

      expect(req.request.body).toEqual({ apiId, listenerType, hosts });
      req.flush(null);
    });
  });

  describe('getLastApiFetch', () => {
    it('should call the API', () => {
      const fakeApi = fakeApiV4({ id: 'my-api-id' });

      const done: string[] = [];
      // First call
      apiV2Service.getLastApiFetch(fakeApi.id).subscribe(api => {
        done.push(`first getLastApiFetch: last api "${api.name}" fetch`);
      });

      // Only one call as the second one should be cached
      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`,
          method: 'GET',
        })
        .flush(fakeApi);
      expect(done).toEqual(['first getLastApiFetch: last api "🪐 Planets" fetch']);

      apiV2Service.getLastApiFetch(fakeApi.id).subscribe(api => {
        done.push(`second getLastApiFetch: last api "${api.name}" fetch`);
      });
      expect(done).toEqual(['first getLastApiFetch: last api "🪐 Planets" fetch', 'second getLastApiFetch: last api "🪐 Planets" fetch']);

      // On new get with unmodified api, no new event
      apiV2Service.get(fakeApi.id).subscribe(api => {
        done.push(`get done: with unmodified api "${api.name}"`);
      });
      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`,
          method: 'GET',
        })
        .flush(fakeApi);
      expect(done).toEqual([
        'first getLastApiFetch: last api "🪐 Planets" fetch',
        'second getLastApiFetch: last api "🪐 Planets" fetch',
        'get done: with unmodified api "🪐 Planets"',
      ]);

      // On new get with modified api, new event
      apiV2Service.get(fakeApi.id).subscribe(api => {
        done.push(`get done: with modified api "${api.name}"`);
      });
      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`,
          method: 'GET',
        })
        .flush({
          ...fakeApi,
          name: 'Name updated',
        });

      expect(done).toEqual([
        'first getLastApiFetch: last api "🪐 Planets" fetch',
        'second getLastApiFetch: last api "🪐 Planets" fetch',
        'get done: with unmodified api "🪐 Planets"',
        'first getLastApiFetch: last api "Name updated" fetch',
        'second getLastApiFetch: last api "Name updated" fetch',
        'get done: with modified api "Name updated"',
      ]);
    });

    it('should not use cache if apiId is different', () => {
      const fakeApiOne = fakeApiV4({ id: 'my-api-id' });
      const fakeApiTwo = fakeApiV4({ id: 'my-another-api-id' });

      const done: string[] = [];
      // First call
      apiV2Service
        .getLastApiFetch(fakeApiOne.id)
        .pipe(take(1))
        .subscribe(api => {
          expect(api.name).toEqual(fakeApiOne.name);
          done.push('first');
        });

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApiOne.id}`,
          method: 'GET',
        })
        .flush(fakeApiOne);

      // Second call
      apiV2Service
        .getLastApiFetch(fakeApiTwo.id)
        .pipe(take(1))
        .subscribe(api => {
          expect(api.name).toEqual(fakeApiTwo.name);
          done.push('second');
        });

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApiTwo.id}`,
          method: 'GET',
        })
        .flush(fakeApiTwo);

      expect(done).toEqual(['first', 'second']);
    });
  });

  describe('rollback', () => {
    it('should call the API', done => {
      const apiId = 'apiId';
      const eventId = 'eventId';

      apiV2Service.rollback(apiId, eventId).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_rollback`,
        method: 'POST',
      });
      expect(req.request.body).toEqual({ eventId });
      req.flush(null);

      // Refresh the API
      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}`,
          method: 'GET',
        })
        .flush(fakeApiV4());
    });
  });

  describe('importSwaggerApi', () => {
    it('should call the API', done => {
      const descriptor = 'dumb descriptor';

      apiV2Service.importSwaggerApi({ payload: descriptor, withDocumentation: false }).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_import/swagger`,
        method: 'POST',
      });
      expect(req.request.body).toEqual({ payload: descriptor, withDocumentation: false });
      req.flush(null);
    });
  });

  describe('updateApiFromSwagger', () => {
    it('should PUT to the API-scoped swagger import endpoint', done => {
      const apiId = 'existing-api';
      const descriptor = { payload: '{}', withDocumentation: true };

      apiV2Service.updateApiFromSwagger(apiId, descriptor).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_import/swagger`,
        method: 'PUT',
      });
      expect(req.request.body).toEqual(descriptor);
      req.flush(null);
    });
  });

  describe('importWsdlApi', () => {
    it('should POST to the WSDL import endpoint', done => {
      const descriptor = { payload: '<definitions/>', type: 'INLINE' as const, withDocumentation: false, withPolicies: ['rest-to-soap'] };

      apiV2Service.importWsdlApi(descriptor).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/_import/wsdl`,
        method: 'POST',
      });
      expect(req.request.body).toEqual(descriptor);
      req.flush(null);
    });
  });

  describe('updateApiFromWsdl', () => {
    it('should PUT to the API-scoped WSDL import endpoint', done => {
      const apiId = 'existing-api';
      const descriptor = { payload: '<definitions/>', type: 'INLINE' as const, withDocumentation: true, withPolicies: [] };

      apiV2Service.updateApiFromWsdl(apiId, descriptor).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_import/wsdl`,
        method: 'PUT',
      });
      expect(req.request.body).toEqual(descriptor);
      req.flush(null);
    });
  });

  describe('updateApiFromDefinition', () => {
    it('should PUT to the API-scoped definition import endpoint', done => {
      const apiId = 'existing-api';
      const definition = { api: { id: apiId, definitionVersion: 'V4' } };

      apiV2Service.updateApiFromDefinition(apiId, definition).subscribe(() => {
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_import/definition`,
        method: 'PUT',
      });
      expect(req.request.body).toEqual(definition);
      req.flush(null);
    });
  });

  describe('refreshLastApiFetch', () => {
    it('should refresh the API', () => {
      const fakeApi = fakeApiV4({ id: 'my-api-id' });

      const done: string[] = [];
      // First call
      apiV2Service.getLastApiFetch(fakeApi.id).subscribe(api => {
        done.push(`getLastApiFetch: last api "${api.name}" fetch`);
      });

      // Only one call as the second one should be cached
      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`,
          method: 'GET',
        })
        .flush(fakeApi);

      apiV2Service.refreshLastApiFetch().subscribe({
        complete: () => {
          done.push('refreshLastApiFetch: api refreshed');
        },
      });

      httpTestingController
        .expectOne({
          url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${fakeApi.id}`,
          method: 'GET',
        })
        .flush({
          ...fakeApi,
          name: 'Name updated',
        });

      expect(done).toEqual([
        'getLastApiFetch: last api "🪐 Planets" fetch',
        'getLastApiFetch: last api "Name updated" fetch',
        'refreshLastApiFetch: api refreshed',
      ]);
    });

    it('should not call the api', done => {
      apiV2Service.refreshLastApiFetch().subscribe({
        error: err => {
          done.fail(err);
        },
        complete: () => {
          done();
        },
      });

      httpTestingController.expectNone(`${CONSTANTS_TESTING.env.v2BaseURL}/apis`);
    });
  });

  describe('importPathMappings', () => {
    it('should POST the page import and refresh the API', done => {
      const apiId = 'apiId';
      apiV2Service.get(apiId).subscribe();
      httpTestingController
        .expectOne({ url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}`, method: 'GET' })
        .flush(fakeApiV4({ id: apiId }));

      apiV2Service.importPathMappings(apiId, { pageId: 'page-1', overwrite: true }).subscribe(response => {
        expect(response).toEqual({ pathMappings: ['/pets/:petId'] });
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/path-mappings/_import`,
        method: 'POST',
      });
      expect(req.request.body).toEqual({ pageId: 'page-1', overwrite: true });
      req.flush({ pathMappings: ['/pets/:petId'] });

      httpTestingController
        .expectOne({ url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}`, method: 'GET' })
        .flush(fakeApiV4({ id: apiId }));
    });
  });

  describe('migrateToV4', () => {
    it('should POST to migrate endpoint without mode', done => {
      const apiId = 'my-api-id';

      apiV2Service.migrateToV4(apiId).subscribe(res => {
        expect(res).toEqual({ state: 'MIGRATABLE', issues: [] });
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_migrate`,
        method: 'POST',
      });
      expect(req.request.params.keys().length).toBe(0);
      req.flush({ state: 'MIGRATABLE', issues: [] });
    });

    it('should POST to migrate endpoint with mode=DRY_RUN', done => {
      const apiId = 'my-api-id';

      apiV2Service.migrateToV4(apiId, 'DRY_RUN').subscribe(res => {
        expect(res).toEqual({ state: 'MIGRATABLE', issues: [] });
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_migrate?mode=DRY_RUN`,
        method: 'POST',
      });
      req.flush({ state: 'MIGRATABLE', issues: [] });
    });

    it('should POST to migrate endpoint with mode=FORCE', done => {
      const apiId = 'my-api-id';

      apiV2Service.migrateToV4(apiId, 'FORCE').subscribe(res => {
        expect(res).toEqual({ state: 'MIGRATED', issues: [] });
        done();
      });

      const req = httpTestingController.expectOne({
        url: `${CONSTANTS_TESTING.env.v2BaseURL}/apis/${apiId}/_migrate?mode=FORCE`,
        method: 'POST',
      });
      req.flush({ state: 'MIGRATED', issues: [] });
    });
  });
});
