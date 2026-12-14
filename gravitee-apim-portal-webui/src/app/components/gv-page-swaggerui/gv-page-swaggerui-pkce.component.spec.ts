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

import { HttpClientTestingModule } from '@angular/common/http/testing';
import { CUSTOM_ELEMENTS_SCHEMA } from '@angular/core';
import { createComponentFactory, mockProvider, Spectator } from '@ngneat/spectator/jest';

import * as path from 'path';
import { execFileSync } from 'child_process';

import { PageService } from '../../services/page.service';

import { GvPageSwaggerUIComponent } from './gv-page-swaggerui.component';

// setup-jest.ts replaces swagger-ui with a stub, and Jest would resolve its CommonJS build, which never had the PKCE bug.
// This suite runs the swagger-ui that esbuild bundles for the app instead: the `browser.import` entry of swagger-ui's
// exports map selects its ES core bundle, so the platform is the only option it needs.
jest.mock('swagger-ui', () => mockSwaggerUiBundledLikeThePortalBuild());

function mockSwaggerUiBundledLikeThePortalBuild(): unknown {
  const portalRoot = path.resolve(__dirname, '../../../..');
  const script = `
    const esbuild = require(require.resolve('esbuild', { paths: [require('path').dirname(require.resolve('@angular/build'))] }));
    const result = esbuild.buildSync({
      stdin: { contents: "import SwaggerUI from 'swagger-ui'; globalThis.portalSwaggerUI = SwaggerUI;", resolveDir: ${JSON.stringify(portalRoot + '/src')}, loader: 'ts' },
      tsconfig: ${JSON.stringify(portalRoot + '/tsconfig.app.json')},
      bundle: true,
      write: false,
      format: 'iife',
      platform: 'browser',
      define: { 'process.env.NODE_ENV': '"production"' },
      logLevel: 'error',
    });
    process.stdout.write(result.outputFiles[0].text);
  `;
  const bundle = execFileSync(process.execPath, ['-e', script], { cwd: portalRoot, maxBuffer: 512 * 1024 * 1024, encoding: 'utf-8' });
  new Function(bundle)();
  const globals = globalThis as unknown as Record<string, unknown>;
  const swaggerUi = globals['portalSwaggerUI'];
  delete globals['portalSwaggerUI'];
  return swaggerUi;
}

async function waitFor<T>(probe: () => T, timeoutMs = 15000): Promise<T> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const result = probe();
    if (result) {
      return result;
    }
    await new Promise(resolve => setTimeout(resolve, 50));
  }
  throw new Error(`Timed out after ${timeoutMs} ms waiting for: ${probe}`);
}

const SPEC = JSON.stringify({
  openapi: '3.0.0',
  info: { title: 'Petstore', version: '1.0.0' },
  paths: {
    '/pets': {
      get: { summary: 'List pets', security: [{ oauth: ['pets:read'] }], responses: { '200': { description: 'OK' } } },
    },
  },
  components: {
    securitySchemes: {
      oauth: {
        type: 'oauth2',
        flows: {
          authorizationCode: {
            authorizationUrl: 'https://idp.invalid/oauth2/authorize',
            tokenUrl: 'https://idp.invalid/oauth2/token',
            scopes: { 'pets:read': 'read pets' },
          },
        },
      },
    },
  },
});

describe('GvPageSwaggerUIComponent OAuth2 with PKCE', () => {
  const createComponent = createComponentFactory({
    component: GvPageSwaggerUIComponent,
    schemas: [CUSTOM_ELEMENTS_SCHEMA],
    imports: [HttpClientTestingModule],
    providers: [
      mockProvider(PageService, {
        getCurrentPage: () => ({ content: SPEC, configuration: { use_pkce: true, try_it: true, try_it_anonymous: true } }) as never,
      }),
    ],
  });

  let spectator: Spectator<GvPageSwaggerUIComponent>;
  const uncaughtErrors: unknown[] = [];
  const onError = (event: ErrorEvent) => uncaughtErrors.push(event.error ?? event.message);

  beforeEach(() => {
    uncaughtErrors.length = 0;
    window.addEventListener('error', onError);
    spectator = createComponent();
  });

  afterEach(() => window.removeEventListener('error', onError));

  it('should open the authorization URL with an S256 code challenge', async () => {
    const openSpy = jest.spyOn(window, 'open').mockImplementation(() => null);

    spectator.click(await waitFor(() => spectator.query('.auth-wrapper button.authorize')));
    spectator.click(await waitFor(() => spectator.query('.modal-ux button.modal-btn.authorize')));

    await waitFor(() => openSpy.mock.calls.length > 0 || uncaughtErrors.length > 0);
    expect(uncaughtErrors).toEqual([]);
    expect(openSpy).toHaveBeenCalledWith(expect.stringContaining('code_challenge_method=S256'));
  }, 60000);
});
