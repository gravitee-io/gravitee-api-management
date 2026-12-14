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

import PortalThemeController from './portalTheme.controller';

describe('Classic theme preview', () => {
  it.each([
    ['classic', 'https://portal.test', 'https://portal.test/classic/'],
    ['next', 'https://portal.test/apim-portal/', 'https://portal.test/apim-portal/classic/'],
    ['next', '', ''],
  ])('targets Classic with deployment %s and URL %s', (defaultPortal, url, expected) => {
    const scope = { $on: jest.fn(), targetURL: '' };
    const constants = { defaultPortal, env: { settings: { portal: { url, uploadMedia: {} } } } };
    new PortalThemeController(null, scope, null, constants, null, null, null);
    expect(scope.targetURL).toBe(expected);
  });
});
