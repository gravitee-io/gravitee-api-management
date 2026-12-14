/*
 * Copyright (C) 2024 The Gravitee team (http://gravitee.io)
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
import { execFileSync } from 'child_process';
import * as path from 'path';

import { ComponentHarness } from '@angular/cdk/testing';
import { TestbedHarnessEnvironment } from '@angular/cdk/testing/testbed';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { waitFor } from '@testing-library/dom';

import { PageSwaggerComponent } from './page-swagger.component';
import { fakePage } from '../../../entities/page/page.fixtures';
import { AppTestingModule } from '../../../testing/app-testing.module';

// Jest resolves swagger-ui to its CommonJS build, which never had the PKCE bug. The application builder (esbuild)
// resolves its browser ES core bundle instead, so this suite runs the swagger-ui that esbuild bundles for the app.
// The `browser.import` entry of swagger-ui's exports map selects that file, so the platform is the only option it needs.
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

class SwaggerOpenAuthorizationsButtonHarness extends ComponentHarness {
  public static hostSelector = '.auth-wrapper button.authorize';

  public async click(): Promise<void> {
    await (await this.host()).click();
  }
}

class SwaggerAuthorizationDialogHarness extends ComponentHarness {
  public static hostSelector = '.modal-ux';
  protected locateActionButtons = this.locatorForAll('button.modal-btn.authorize');

  public async authorize(): Promise<void> {
    const actionButtons = await this.locateActionButtons();
    const buttonTexts = await Promise.all(actionButtons.map(button => button.text()));
    const authorizeButton = actionButtons[buttonTexts.indexOf('Authorize')];
    if (!authorizeButton) {
      throw new Error(`No Authorize button in the authorization dialog, found: ${buttonTexts.join(', ')}`);
    }
    await authorizeButton.click();
  }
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

describe('PageSwaggerComponent OAuth2 with PKCE', () => {
  let fixture: ComponentFixture<PageSwaggerComponent>;
  const uncaughtErrors: unknown[] = [];
  const onError = (event: ErrorEvent) => uncaughtErrors.push(event.error ?? event.message);

  beforeEach(async () => {
    uncaughtErrors.length = 0;
    window.addEventListener('error', onError);
    await TestBed.configureTestingModule({
      imports: [PageSwaggerComponent, AppTestingModule],
    }).compileComponents();

    fixture = TestBed.createComponent(PageSwaggerComponent);
    fixture.componentRef.setInput(
      'page',
      fakePage({ type: 'SWAGGER', content: SPEC, configuration: { use_pkce: true, try_it: true, try_it_anonymous: true } }),
    );
    fixture.detectChanges();
  });

  afterEach(() => {
    window.removeEventListener('error', onError);
    fixture.destroy();
    jest.restoreAllMocks();
  });

  it('should open the authorization URL with an S256 code challenge', async () => {
    const openSpy = jest.spyOn(window, 'open').mockImplementation(() => null);
    const loader = TestbedHarnessEnvironment.loader(fixture);

    const openDialogButton = await waitFor(() => loader.getHarness(SwaggerOpenAuthorizationsButtonHarness));
    await openDialogButton.click();
    const authorizationDialog = await waitFor(() => loader.getHarness(SwaggerAuthorizationDialogHarness));
    await authorizationDialog.authorize();

    await waitFor(() => expect(openSpy).toHaveBeenCalled());
    expect(uncaughtErrors).toEqual([]);
    expect(openSpy).toHaveBeenCalledWith(expect.stringContaining('code_challenge_method=S256'));
  }, 60000);
});
