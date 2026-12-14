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
import { access, cp, mkdir, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { JSDOM } from 'jsdom';

const project = fileURLToPath(new URL('../', import.meta.url));
const dist = join(project, 'dist');
const angular = join(dist, 'angular');
const browser = join(angular, 'browser');
const classic = join(dist, 'classic');
const publicDir = join(classic, 'static-classic');
const productionConfig = process.argv.includes('--production') ? join(project, 'src/assets/config.prod.json') : undefined;
const requiredFiles = ['index.html', 'build.json', 'assets/config.json', 'oauth2-redirect.html', 'oauth2-redirect.js'];
const copyRoot = new Set([
  'assets',
  'icons',
  'images',
  'css',
  'webcomponents',
  'redoc',
  'build.json',
  'favicon.ico',
  'favicon.png',
  'oauth2-redirect.html',
  'oauth2-redirect.js',
]);

await Promise.all(requiredFiles.map(file => access(join(browser, file))));
if (productionConfig) await access(productionConfig);

await rm(classic, { recursive: true, force: true });
await mkdir(publicDir, { recursive: true });

const generated = new Set();
for (const name of await readdir(browser)) {
  if (name === 'index.html') continue;
  const target = copyRoot.has(name) ? classic : publicDir;
  if (target === publicDir) generated.add(name);
  await cp(join(browser, name), join(target, name), { recursive: true });
}
for (const name of await readdir(angular)) {
  if (name !== 'browser') await cp(join(angular, name), join(classic, name), { recursive: true });
}

const page = new JSDOM(await readFile(join(browser, 'index.html'), 'utf8'));
for (const tag of page.window.document.querySelectorAll('script[src], link[href]')) {
  const attr = tag.hasAttribute('src') ? 'src' : 'href';
  const url = tag.getAttribute(attr);
  if (generated.has(url.split('/')[0])) tag.setAttribute(attr, '/static-classic/' + url);
}
await writeFile(join(classic, 'index.html'), page.serialize());
page.window.close();

if (productionConfig) {
  await cp(productionConfig, join(classic, 'assets/config.json'));
}
