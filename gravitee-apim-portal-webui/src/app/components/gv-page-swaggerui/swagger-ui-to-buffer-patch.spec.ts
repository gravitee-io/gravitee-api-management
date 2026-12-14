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
import { readFileSync } from 'fs';
import * as path from 'path';

// swagger-ui's ES core bundle hands sha.js the to-buffer module namespace instead of the function, so computing the
// PKCE code challenge throws. A yarn patch makes the bundle read to-buffer's default export, as the upstream fix
// https://github.com/swagger-api/swagger-ui/pull/11181 does. These checks tell when the patch needs a decision.
const PATCHED_SWAGGER_UI_VERSION = '5.32.15';

const swaggerUiRoot = path.dirname(path.dirname(require.resolve('swagger-ui')));

function findSwaggerUiBumpAdvice(installedVersion: string): string | undefined {
  if (installedVersion === PATCHED_SWAGGER_UI_VERSION) {
    return undefined;
  }
  return (
    `swagger-ui moved from ${PATCHED_SWAGGER_UI_VERSION} to ${installedVersion}. If its dist/swagger-ui-es-bundle-core.js ` +
    'already reads to-buffer through its default export (swagger-api/swagger-ui#11181), delete the swagger-ui yarn patch, ' +
    'its package.json resolution and this spec; otherwise regenerate the patch and its resolution for the new version, and update ' +
    'PATCHED_SWAGGER_UI_VERSION.'
  );
}

describe('swagger-ui to-buffer yarn patch', () => {
  it('should still target the installed swagger-ui version', () => {
    const { version } = JSON.parse(readFileSync(path.join(swaggerUiRoot, 'package.json'), 'utf-8'));

    expect(findSwaggerUiBumpAdvice(version)).toBeUndefined();
  });

  it('should make the ES core bundle read to-buffer through its default export', () => {
    const coreBundle = readFileSync(path.join(swaggerUiRoot, 'dist/swagger-ui-es-bundle-core.js'), 'utf-8');
    const toBufferBinding = /import\*as (\w+) from"to-buffer"/.exec(coreBundle)?.[1];

    expect(toBufferBinding).toBeDefined();
    expect(coreBundle).toContain(`exports=${toBufferBinding}.default}`);
    expect(coreBundle).not.toContain(`exports=${toBufferBinding}}`);
  });
});
