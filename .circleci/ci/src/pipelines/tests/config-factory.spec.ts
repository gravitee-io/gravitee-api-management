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
import * as fs from 'fs';
import { parse } from 'yaml';
import { initDynamicConfig } from '../config-factory';

describe('Continued config', () => {
  it('should declare every parameter of the setup config, or CircleCI rejects the trigger that sends it', () => {
    const setup = parse(fs.readFileSync('../config.yml', 'utf-8'));
    const continued = parse(initDynamicConfig().stringify());

    expect(Object.keys(continued.parameters)).toEqual(expect.arrayContaining(Object.keys(setup.parameters)));
  });
});
