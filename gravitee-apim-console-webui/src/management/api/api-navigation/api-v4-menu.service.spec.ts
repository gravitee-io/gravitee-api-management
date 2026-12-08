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
import { beforeEach, describe, expect, it } from '@jest/globals';
import { TestBed } from '@angular/core/testing';
import { LICENSE_CONFIGURATION_TESTING } from '@gravitee/ui-particles-angular';

import { ApiV4MenuService } from './api-v4-menu.service';

import { GioTestingModule } from '../../../shared/testing';
import { GioTestingPermissionProvider } from '../../../shared/components/gio-permission/gio-permission.service';
import { EnvironmentSettingsService } from '../../../services-ngx/environment-settings.service';
import { ApiDocumentationV2Service } from '../../../services-ngx/api-documentation-v2.service';
import { fakeApiV4 } from '../../../entities/management-api-v2';

describe('ApiV4MenuService', () => {
  let service: ApiV4MenuService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        ApiV4MenuService,
        { provide: 'LicenseConfiguration', useValue: LICENSE_CONFIGURATION_TESTING },
        {
          provide: GioTestingPermissionProvider,
          useValue: ['api-log-r', 'api-log-u'],
        },
        {
          provide: EnvironmentSettingsService,
          useValue: {
            getSnapshot: () => ({ apiScore: { enabled: false } }),
          },
        },
        {
          provide: ApiDocumentationV2Service,
          useValue: {
            getApiPortalUrl: () => 'portal-url',
            getApiNotInPortalTooltip: () => 'tooltip',
          },
        },
      ],
      imports: [GioTestingModule],
    });
  });

  it('should be created', () => {
    service = TestBed.inject(ApiV4MenuService);
    expect(service).toBeTruthy();
  });

  it('should include Webhooks menu when webhook entrypoint is present', () => {
    service = TestBed.inject(ApiV4MenuService);
    const api = fakeApiV4();

    const menu = service.getMenu(api);

    expect(menu.subMenuItems.some(item => item.displayName === 'Webhooks')).toBe(true);
  });

  it('should not include Webhooks menu when webhook entrypoint is absent', () => {
    service = TestBed.inject(ApiV4MenuService);
    const api = fakeApiV4(base => ({
      ...base,
      listeners: [
        {
          type: 'HTTP',
          entrypoints: [{ type: 'http-proxy' }],
        },
      ],
    }));

    const menu = service.getMenu(api);

    expect(menu.subMenuItems.some(item => item.displayName === 'Webhooks')).toBe(false);
  });

  it('should include Webhooks menu when user has api-log-r permission', () => {
    service = TestBed.inject(ApiV4MenuService);
    const api = fakeApiV4();

    const menu = service.getMenu(api);

    expect(menu.subMenuItems.some(item => item.displayName === 'Webhooks')).toBe(true);
  });

  it('should include Webhooks menu when user has api-log-u permission', () => {
    TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-log-u'] });
    service = TestBed.inject(ApiV4MenuService);

    const api = fakeApiV4();
    const menu = service.getMenu(api);

    expect(menu.subMenuItems.some(item => item.displayName === 'Webhooks')).toBe(true);
  });

  it('should not include Webhooks menu when user lacks api-log-r and api-log-u permissions', () => {
    TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-definition-r'] });
    service = TestBed.inject(ApiV4MenuService);

    const api = fakeApiV4();
    const menu = service.getMenu(api);

    expect(menu.subMenuItems.some(item => item.displayName === 'Webhooks')).toBe(false);
  });

  describe('Entrypoints menu tabs', () => {
    const httpListener = {
      type: 'HTTP' as const,
      paths: [{ path: '/test' }],
      entrypoints: [{ type: 'http-proxy' }],
    };

    it('should expose Entrypoints and CORS tabs for MCP_PROXY (no MCP Entrypoint, no Response Templates)', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-response_templates-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({
        type: 'MCP_PROXY',
        listeners: [{ ...httpListener, entrypoints: [{ type: 'mcp-proxy' }] }],
      });

      const menu = service.getMenu(api);
      const entrypoints = menu.subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints).toBeDefined();
      expect(entrypoints.tabs?.map(t => t.displayName)).toEqual(['Entrypoints', 'CORS']);
    });

    it('should expose Entrypoints, MCP Entrypoint, Response Templates and CORS tabs for PROXY', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-response_templates-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'PROXY', listeners: [httpListener] });

      const menu = service.getMenu(api);
      const entrypoints = menu.subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs?.map(t => t.displayName)).toEqual(['Entrypoints', 'MCP Entrypoint', 'Response Templates', 'CORS']);
    });

    it('should render a single Entrypoints route (no tabs) for NATIVE', () => {
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'NATIVE' });
      const menu = service.getMenu(api);
      const entrypoints = menu.subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs).toBeUndefined();
      expect(entrypoints.routerLink).toBe('v4/entrypoints');
    });

    it('should expose Entrypoints and CORS tabs for LLM_PROXY (no MCP Entrypoint, no Response Templates)', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-response_templates-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'LLM_PROXY', listeners: [httpListener] });
      const menu = service.getMenu(api);
      const entrypoints = menu.subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs?.map(t => t.displayName)).toEqual(['Entrypoints', 'CORS']);
      expect(entrypoints.tabs?.map(t => t.routerLink)).toEqual(['v4/entrypoints', 'v4/cors']);
    });

    it('should show Path Mappings for a PROXY API with an HTTP listener when the user can read the definition', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-definition-r', 'api-response_templates-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'PROXY', listeners: [httpListener] });
      const entrypoints = service.getMenu(api).subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs?.map(t => t.displayName)).toEqual([
        'Entrypoints',
        'MCP Entrypoint',
        'Response Templates',
        'CORS',
        'Path Mappings',
      ]);
      expect(entrypoints.tabs?.at(-1)?.routerLink).toBe('v4/path-mappings');
    });

    it('should show Path Mappings for a MESSAGE API with an HTTP listener', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-definition-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'MESSAGE', listeners: [httpListener] });
      const entrypoints = service.getMenu(api).subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs?.some(tab => tab.displayName === 'Path Mappings')).toBe(true);
    });

    it('should hide Path Mappings for a TCP-only PROXY API', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-definition-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({
        type: 'PROXY',
        listeners: [{ type: 'TCP', entrypoints: [{ type: 'tcp-proxy' }] }],
      });
      const entrypoints = service.getMenu(api).subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs?.some(tab => tab.displayName === 'Path Mappings')).toBe(false);
    });

    it('should hide Path Mappings for a NATIVE API', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-definition-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'NATIVE' });
      const entrypoints = service.getMenu(api).subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs).toBeUndefined();
    });

    it('should hide Path Mappings for a MESSAGE API whose only listener is SUBSCRIPTION', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-definition-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({
        type: 'MESSAGE',
        listeners: [{ type: 'SUBSCRIPTION', entrypoints: [{ type: 'webhook' }] }],
      });
      const entrypoints = service.getMenu(api).subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs?.some(tab => tab.displayName === 'Path Mappings')).toBe(false);
    });

    it('should hide Path Mappings without api-definition-r', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-response_templates-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'PROXY', listeners: [httpListener] });
      const entrypoints = service.getMenu(api).subMenuItems.find(item => item.displayName === 'Entrypoints');

      expect(entrypoints.tabs?.some(tab => tab.displayName === 'Path Mappings')).toBe(false);
    });
  });

  describe('API Traffic menu header', () => {
    beforeEach(() => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-analytics-r'] });
      service = TestBed.inject(ApiV4MenuService);
    });

    it.each([
      ['NATIVE', undefined],
      ['PROXY', undefined],
      ['MCP_PROXY', undefined],
      ['LLM_PROXY', undefined],
      ['AUTHZ', undefined],
      ['MESSAGE', { title: 'API Traffic' }],
    ] as const)('apiType %s -> header %p', (type, expected) => {
      const apiTraffic = service.getMenu(fakeApiV4({ type })).subMenuItems.find(item => item.displayName === 'API Traffic');
      expect(apiTraffic?.header).toEqual(expected);
    });
  });

  describe('Logs menu for NATIVE API', () => {
    it('should include Logs menu pointing to v4/runtime-logs-native when user has api-native_log-r permission', () => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-native_log-r'] });
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'NATIVE' });
      const menu = service.getMenu(api);

      const logsEntry = menu.subMenuItems.find(item => item.displayName === 'Logs');
      expect(logsEntry).toBeDefined();
      expect(logsEntry.routerLink).toBe('v4/runtime-logs-native');
    });

    it('should not include Logs menu for NATIVE API when user has only api-log-r permission', () => {
      service = TestBed.inject(ApiV4MenuService);

      const api = fakeApiV4({ type: 'NATIVE' });
      const menu = service.getMenu(api);

      expect(menu.subMenuItems.some(item => item.displayName === 'Logs')).toBe(false);
    });
  });

  describe('Alerts menu', () => {
    beforeEach(() => {
      TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-alert-r'] });
      service = TestBed.inject(ApiV4MenuService);
    });

    it('should not include Alerts menu for NATIVE API', () => {
      const menu = service.getMenu(fakeApiV4({ type: 'NATIVE' }));

      expect(menu.subMenuItems.some(item => item.displayName === 'Alerts')).toBe(false);
    });

    it.each(['PROXY', 'MESSAGE', 'MCP_PROXY'] as const)('should include Alerts menu for %s', type => {
      const menu = service.getMenu(fakeApiV4({ type }));

      expect(menu.subMenuItems.some(item => item.displayName === 'Alerts')).toBe(true);
    });
  });

  it('should include Policies menu when user has api-definition-r permission', () => {
    TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-definition-r'] });
    service = TestBed.inject(ApiV4MenuService);

    const menu = service.getMenu(fakeApiV4());

    expect(menu.subMenuItems.some(item => item.displayName === 'Policies')).toBe(true);
  });

  it('should not include Policies menu when user lacks api-definition-r permission', () => {
    TestBed.overrideProvider(GioTestingPermissionProvider, { useValue: ['api-plan-r', 'api-plan-u'] });
    service = TestBed.inject(ApiV4MenuService);

    const menu = service.getMenu(fakeApiV4());

    expect(menu.subMenuItems.some(item => item.displayName === 'Policies')).toBe(false);
  });
});
