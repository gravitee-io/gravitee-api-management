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
import * as path from 'path';

const LISTEN_DIRECTIVE = /^\s*listen\s/;

function readNginxConfig(file: string): { listen: string[]; rest: string[] } {
  const lines = fs.readFileSync(path.resolve(__dirname, '../../docker/config', file), 'utf8').split('\n');
  return {
    listen: lines.filter(line => LISTEN_DIRECTIVE.test(line)).map(line => line.trim()),
    rest: lines.filter(line => !LISTEN_DIRECTIVE.test(line)),
  };
}

describe.each(['default', 'default-next'])('nginx config used when IPV4_ONLY is set (%s)', name => {
  it('should only differ from the dual-stack config by its listen directives', () => {
    expect(readNginxConfig(`${name}.no-ipv6.conf`).rest).toEqual(readNginxConfig(`${name}.conf`).rest);
  });

  it('should not listen on IPv6', () => {
    expect(readNginxConfig(`${name}.no-ipv6.conf`).listen).toEqual(['listen $HTTP_PORT;', 'listen $HTTPS_PORT;']);
  });
});
