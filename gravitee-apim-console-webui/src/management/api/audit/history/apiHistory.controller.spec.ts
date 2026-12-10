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
import angular, { IScope } from 'angular';

import { of } from 'rxjs';

import { readFileSync } from 'fs';
import { join } from 'path';

import ApiHistoryControllerAjs from './apiHistory.controller.ajs';

const historyTemplate = readFileSync(join(__dirname, 'apiHistory.html'), 'utf8');

describe('ApiHistoryControllerAjs', () => {
  let controller: ApiHistoryControllerAjs;
  let mockNgGroupV2Service: any;

  beforeEach(() => {
    mockNgGroupV2Service = {
      listById: jest.fn(),
    };

    controller = new ApiHistoryControllerAjs(
      {} as any, // $mdDialog
      {} as any, // ApiService
      {} as any, // NotificationService
      {} as any, // PolicyService
      {} as any, // ResourceService
      {} as any, // FlowService
      {} as any, // ngApiV2Service
      mockNgGroupV2Service,
    );
  });

  describe('canRollback', () => {
    it('allows rollback for an API managed in the console', () => {
      (controller as any).api = { definition_context: { origin: 'management' } };
      expect(controller.canRollback()).toBe(true);
    });

    it('hides rollback for an API managed by automation', () => {
      (controller as any).api = { definition_context: { origin: 'kubernetes' } };
      expect(controller.canRollback()).toBe(false);
    });
  });

  describe('rollbackOffered', () => {
    const payload = JSON.stringify({ definition: JSON.stringify({ name: 'api', plans: [] }) });
    const published = { id: 'event-2', payload };
    const older = { event: { id: 'event-1', payload } };
    const toDeploy = { isCurrentAPI: true, event: { payload } };

    function select(origin: string, timeline: any[], selected: any) {
      (controller as any).api = { definition_context: { origin } };
      (controller as any).events = [published];
      (controller as any).eventsTimeline = timeline;
      (controller as any).studio = {};
      controller.selectEvent(selected);
    }

    function compileHistory(historyController: ApiHistoryControllerAjs) {
      const injector = angular.injector(['ng']);
      const $compile = injector.get('$compile');
      const $rootScope = injector.get('$rootScope');
      const scope = $rootScope.$new() as IScope & { $ctrl: ApiHistoryControllerAjs };
      scope.$ctrl = historyController;
      const compiled = $compile(`<div>${historyTemplate}</div>`)(scope);
      scope.$digest();
      return compiled;
    }

    it('does not offer rollback the first time an older deployment of a managed API is selected', () => {
      select('KUBERNETES', [{ event: published }, older], older);
      expect(controller.rollbackOffered).toBe(false);
    });

    it('offers rollback for an older deployment of an API managed in the console', () => {
      select('management', [{ event: published }, older], older);
      expect(controller.rollbackOffered).toBe(true);
    });

    it('does not offer rollback for the latest published deployment', () => {
      select('management', [{ event: published }], { event: published });
      expect(controller.rollbackOffered).toBe(false);
    });

    it('offers rollback of the published deployment when undeployed changes exist', () => {
      select('management', [toDeploy, { event: published }], { event: published });
      expect(controller.rollbackOffered).toBe(true);
    });

    it('does not offer that rollback when the API is managed by automation', () => {
      select('kubernetes', [toDeploy, { event: published }], { event: published });
      expect(controller.rollbackOffered).toBe(false);
    });

    it('does not offer rollback for the undeployed changes row', () => {
      select('management', [toDeploy, { event: published }], toDeploy);
      expect(controller.rollbackOffered).toBe(false);
    });

    it('clears the offer when the selection is cleared', () => {
      select('management', [{ event: published }, older], older);
      controller.clearDataSelected();
      expect(controller.rollbackOffered).toBe(false);
    });

    it('leaves the Rollback button out of the page after the first selection on a managed API', () => {
      select('KUBERNETES', [{ event: published }, older], older);

      const element = compileHistory(controller);
      expect(element[0].querySelector('[data-testid="api-history-rollback-button"]')).toBeNull();
      element.remove();
    });

    it('renders the Rollback button after the first selection on an API managed in the console', () => {
      select('management', [{ event: published }, older], older);

      const element = compileHistory(controller);
      expect(element[0].querySelector('[data-testid="api-history-rollback-button"]')).not.toBeNull();
      element.remove();
    });
  });

  describe('fetchGroupsConsumed', () => {
    it('should fetch and set groups correctly when payloads are valid', () => {
      const mockResponse = {
        data: {
          content: [{ payload: '{"groups":["group1","group2"]}' }, { payload: '{"groups":["group2","group3"]}' }],
        },
      };
      const mockGroups = ['group1', 'group2', 'group3'];
      mockNgGroupV2Service.listById = jest.fn(() => of(mockGroups));

      controller.fetchGroupsConsumed(mockResponse);

      expect(mockNgGroupV2Service.listById).toHaveBeenCalledWith(['group1', 'group2', 'group3'], 1, 3);
      expect(mockNgGroupV2Service.listById).toHaveBeenCalledTimes(1);

      setTimeout(() => {
        expect(controller.groups).toBe(mockGroups);
      });
    });

    it('should set groups to empty array if no groups are found', () => {
      const mockResponse = {
        data: {
          content: [{ payload: '{"somethingElse":["value1"]}' }, { payload: '{"anotherKey":["value2"]}' }],
        },
      };
      mockNgGroupV2Service.listById = jest.fn(() => of([]));

      controller.fetchGroupsConsumed(mockResponse);

      expect(mockNgGroupV2Service.listById).toHaveBeenCalledWith([], 1, 0);
      expect(mockNgGroupV2Service.listById).toHaveBeenCalledTimes(1);

      setTimeout(() => {
        expect(controller.groups).toEqual([]);
      });
    });

    it('should handle empty content array', () => {
      const mockResponse = {
        data: {
          content: [],
        },
      };
      mockNgGroupV2Service.listById = jest.fn(() => of([]));

      controller.fetchGroupsConsumed(mockResponse);

      expect(mockNgGroupV2Service.listById).toHaveBeenCalledWith([], 1, 0);
      expect(mockNgGroupV2Service.listById).toHaveBeenCalledTimes(1);

      setTimeout(() => {
        expect(controller.groups).toEqual([]);
      });
    });

    it('should handle null groups in payload', () => {
      const mockResponse = {
        data: {
          content: [{ payload: '{"groups":null}' }, { payload: '{"groups":["group1"]}' }],
        },
      };
      const mockGroups = ['group1'];
      mockNgGroupV2Service.listById = jest.fn(() => of(mockGroups));

      controller.fetchGroupsConsumed(mockResponse);

      expect(mockNgGroupV2Service.listById).toHaveBeenCalledWith(['group1'], 1, 1);
      expect(mockNgGroupV2Service.listById).toHaveBeenCalledTimes(1);

      setTimeout(() => {
        expect(controller.groups).toBe(mockGroups);
      });
    });

    it('should handle undefined groups in payload', () => {
      const mockResponse = {
        data: {
          content: [
            { payload: '{}' }, // undefined groups
            { payload: '{"groups":["group1"]}' },
          ],
        },
      };
      const mockGroups = ['group1'];
      mockNgGroupV2Service.listById = jest.fn(() => of(mockGroups));

      controller.fetchGroupsConsumed(mockResponse);

      expect(mockNgGroupV2Service.listById).toHaveBeenCalledWith(['group1'], 1, 1);
      expect(mockNgGroupV2Service.listById).toHaveBeenCalledTimes(1);

      setTimeout(() => {
        expect(controller.groups).toBe(mockGroups);
      });
    });

    it('should deduplicate group IDs', () => {
      const mockResponse = {
        data: {
          content: [
            { payload: '{"groups":["group1","group2"]}' },
            { payload: '{"groups":["group2","group1"]}' }, // duplicate IDs
            { payload: '{"groups":["group3","group2"]}' }, // more duplicates
          ],
        },
      };
      const mockGroups = ['group1', 'group2', 'group3'];
      mockNgGroupV2Service.listById = jest.fn(() => of(mockGroups));

      controller.fetchGroupsConsumed(mockResponse);

      expect(mockNgGroupV2Service.listById).toHaveBeenCalledWith(['group1', 'group2', 'group3'], 1, 3);
      expect(mockNgGroupV2Service.listById).toHaveBeenCalledTimes(1);

      setTimeout(() => {
        expect(controller.groups).toBe(mockGroups);
      });
    });
  });

  describe('reorganizeEvent', () => {
    it('should extract groups from definition and convert them to names', () => {
      controller.groups = [
        { id: 'c70ebce0-e738-4201-8ebc-e0e73822017b', name: 'Free' },
        { id: 'another-group-id', name: 'Premium' },
      ];
      const mockEvent = {
        definition:
          '{"name":"test-api","version":"1","groups":["c70ebce0-e738-4201-8ebc-e0e73822017b"],"path_mappings":["/api/v1","/api/v2"]}',
        description: 'Test API Description',
      };

      const result = controller['reorganizeEvent'](mockEvent);

      expect(result.groups).toEqual(['Free']);

      // Verify other properties are preserved
      expect(result.name).toBe('test-api');
      expect(result.version).toBe('1');
      expect(result.description).toBe('Test API Description');
      expect(result.path_mappings).toEqual(['/api/v1', '/api/v2']);
    });
  });
});
