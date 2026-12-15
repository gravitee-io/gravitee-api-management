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
import { access, cp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { dirname, join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { JSDOM } from 'jsdom';

const project = dirname(dirname(fileURLToPath(import.meta.url)));
const staticPath = '/static-next/';

async function writeEntry(browser, next, name) {
  const page = new JSDOM(await readFile(join(browser, name), 'utf8'));
  const document = page.window.document;
  for (const tag of document.querySelectorAll(
    'script[src], link[rel="modulepreload"][href], link[rel="stylesheet"][href], link[rel="preload"][href]',
  )) {
    const attr = tag.hasAttribute('src') ? 'src' : 'href';
    const url = tag.getAttribute(attr);
    if (!url.startsWith('assets/') && !/^(?:[a-z]+:|\/|#)/i.test(url)) tag.setAttribute(attr, staticPath + url);
  }
  await writeFile(join(next, name), page.serialize());
  page.window.close();
}

export async function packageNext(angularOutput, next) {
  const browser = join(angularOutput, 'browser');
  const publicDir = join(next, 'static-next');
  const entries = ['index.html', 'oauth2-redirect.html'];
  const rootFiles = [...entries, 'build.json'];
  const separate = new Set([...rootFiles, 'assets']);
  // A standalone repack needs the compiler output before it can replace the existing distribution.
  await Promise.all([...rootFiles, 'assets/config.json', 'assets/redoc/redoc.standalone.js'].map(file => access(join(browser, file))));
  // Only the Next output is rebuilt. The independent Angular output is also used by the dev server.
  await rm(next, { recursive: true, force: true });
  await cp(browser, publicDir, { recursive: true, filter: path => !separate.has(relative(browser, path)) });
  await cp(join(browser, 'assets'), join(next, 'assets'), { recursive: true });
  for (const name of entries) await writeEntry(browser, next, name);
  await cp(join(browser, 'build.json'), join(next, 'build.json'));
  for (const file of await readdir(angularOutput)) {
    if (file !== 'browser') await cp(join(angularOutput, file), join(next, file), { recursive: true });
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const angularOutput = join(project, 'dist/angular');
  const next = join(dirname(project), 'gravitee-apim-portal-webui/dist/next');
  await packageNext(angularOutput, next);
}
