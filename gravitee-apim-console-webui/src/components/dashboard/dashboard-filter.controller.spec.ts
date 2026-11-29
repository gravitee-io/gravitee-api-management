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
import DashboardFilterController from './dashboard-filter.controller';

describe('DashboardFilterController', () => {
  let controller: DashboardFilterController;

  beforeEach(() => {
    const $rootScope = { $on: jest.fn().mockReturnValue(jest.fn()) };
    controller = new DashboardFilterController($rootScope as any, { navigate: jest.fn() } as any, {} as any, jest.fn() as any);
  });

  it('should keep a value holding a space as a single term', () => {
    controller.addFieldFilter({ field: 'user_agent.name', key: 'Chrome Mobile', name: 'Chrome Mobile' }, false);
    controller.addFieldFilter({ field: 'user_agent.name', key: 'Firefox', name: 'Firefox' }, false);

    expect(controller['fields']['user_agent.name'].query).toEqual(String.raw`(user_agent.name:Chrome\\ Mobile OR user_agent.name:Firefox)`);
  });

  it('should keep a value holding a space as a single term once another value is removed', () => {
    controller.addFieldFilter({ field: 'geoip.city_name', key: 'New York', name: 'New York' }, false);
    controller.addFieldFilter({ field: 'geoip.city_name', key: 'Paris', name: 'Paris' }, false);

    controller.removeFilter('geoip.city_name', 'Paris', true);

    expect(controller['fields']['geoip.city_name'].query).toEqual(String.raw`(geoip.city_name:New\\ York)`);
  });

  it('should keep quoting paths and hosts', () => {
    controller.addFieldFilter({ field: 'path', key: '/my path', name: '/my path' }, false);

    expect(controller['fields']['path'].query).toEqual(String.raw`(path:\"/my path\")`);
  });
});
