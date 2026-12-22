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
import { BACKEND_SUITES } from '../analysed-projects';

/**
 * Holds the predicates of the backend suites to the poms: a change to a module must run every suite
 * whose tests depend on it. Reads the reactor of the working tree, as Maven would.
 */
const ROOT = path.resolve(__dirname, '../../../../../..');

type Module = { directory: string; parent?: string; dependencies: { artifactId: string; scope: string }[] };

const tag = (xml: string, name: string) => new RegExp(`<${name}>\\s*([^<]*?)\\s*</${name}>`).exec(xml)?.[1];
const blocks = (xml: string, name: string) => [...xml.matchAll(new RegExp(`<${name}>[\\s\\S]*?</${name}>`, 'g'))].map(([block]) => block);
const without = (xml: string, name: string) => xml.replace(new RegExp(`<${name}>[\\s\\S]*?</${name}>`, 'g'), '');

/** Every module reachable from the root pom, all profiles included, by artifactId. */
function readReactor(directory = '', modules = new Map<string, Module>()): Map<string, Module> {
  const pom = fs.readFileSync(path.join(ROOT, directory, 'pom.xml'), 'utf-8').replace(/<!--[\s\S]*?-->/g, '');
  const own = ['parent', 'dependencyManagement', 'build', 'exclusions'].reduce(without, pom);
  const artifactId = tag(without(own, 'dependencies'), 'artifactId')!;
  if (!modules.has(artifactId)) {
    modules.set(artifactId, {
      directory,
      parent: tag(blocks(pom, 'parent')[0] ?? '', 'artifactId'),
      dependencies: blocks(own, 'dependency').map((it) => ({ artifactId: tag(it, 'artifactId')!, scope: tag(it, 'scope') ?? 'compile' })),
    });
    [...own.matchAll(/<module>\s*([^<]*?)\s*<\/module>/g)].forEach(([, child]) => readReactor(path.join(directory, child), modules));
  }
  return modules;
}

const reactor = readReactor();

function declared(artifactId: string): Module['dependencies'] {
  const pom = reactor.get(artifactId);
  return pom ? [...pom.dependencies, ...(pom.parent ? declared(pom.parent) : [])] : [];
}

/** What the tests of a module resolve: all it declares, then what that brings at compile or runtime. */
function testClasspath(artifactId: string): string[] {
  const seen = new Set<string>();
  const queue = declared(artifactId).map((it) => it.artifactId);
  for (let current = queue.pop(); current !== undefined; current = queue.pop()) {
    if (reactor.has(current) && !seen.has(current)) {
      seen.add(current);
      queue.push(
        ...declared(current)
          .filter(({ scope }) => ['compile', 'runtime'].includes(scope))
          .map((it) => it.artifactId),
      );
    }
  }
  return [...seen];
}

const GATEWAY_INTEGRATION_TESTS = 'gravitee-apim-gateway/gravitee-apim-gateway-integration-tests';
const MODULES_BY_SUITE: Record<string, (directory: string) => boolean> = {
  'Test definition & common': (it) => /^gravitee-apim-(definition|common)(\/|$)/.test(it),
  'Test gateway': (it) => it.startsWith('gravitee-apim-gateway/') && it !== GATEWAY_INTEGRATION_TESTS,
  'Test gateway integration': (it) => it === GATEWAY_INTEGRATION_TESTS,
  'Test rest-api': (it) => it.startsWith('gravitee-apim-rest-api/'),
  'Test plugins': (it) => it.startsWith('gravitee-apim-plugin/'),
  'Test reporters': (it) => it.startsWith('gravitee-apim-reporter/'),
  'Test repository': (it) => it.startsWith('gravitee-apim-repository/'),
  'Test gamma': (it) => it.startsWith('gravitee-gamma/'),
};

describe('a change to a module runs the suites whose tests depend on it', () => {
  it.each(Object.entries(MODULES_BY_SUITE))('%s', (suiteName, runs) => {
    const { predicate } = BACKEND_SUITES.find((suite) => suite.suiteName === suiteName)!;
    // Modules without tests count too: their first test may come without a pom change to trigger this.
    const modules = [...reactor].filter(([, { directory }]) => runs(directory));
    expect(modules).not.toHaveLength(0);

    const dependencies = new Set(modules.flatMap(([artifactId]) => testClasspath(artifactId)).map((it) => reactor.get(it)!.directory));
    // A module listed here is missing from the dependencies of the suite, in changed-files.ts.
    expect([...dependencies].filter((directory) => !predicate([`${directory}/src/main/java/A.java`])).sort()).toEqual([]);
  });
});
