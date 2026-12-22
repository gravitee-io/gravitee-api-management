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
import { spawn } from 'node:child_process';

import { isBlank } from './string';

/**
 * The ref to diff from: the common commit when we know it, the base branch otherwise.
 * `GIT_COMMON_COMMIT_HASH` is read as `process.env.X ?? ''`, so an API response without
 * `base.sha` reaches us as an empty string rather than undefined — hence a blank check.
 */
export const diffRef = (commonCommitHash: string, baseBranch: string): string =>
  isBlank(commonCommitHash) ? baseBranch : commonCommitHash;

/**
 * Returns the files changed between 2 commits
 * @param from sha of the commit where to start
 * @param to sha of the commit where to stop. Choose HEAD if undefined
 * @return {string[]} Changed file paths, relative to the repository root, each listed once
 */
export const changedFiles = async (from: string, to = 'HEAD'): Promise<string[]> => {
  const stdout = await run('git', diffArgs(from, to));
  return toChangedPaths(stdout);
};

export const toChangedPaths = (stdout: string): string[] =>
  stdout
    .split('\n')
    .filter(removeDuplicate)
    .filter((f) => f.length > 0);

// Three dots: diff from the merge base, so what the base branch gained since this branch started
// is not reported as a change of this branch.
const diffArgs = (from: string, to: string) => ['--no-pager', 'diff', '--name-only', `${from}...${to}`];
const removeDuplicate = (path: string, index: number, arr: string[]) => arr.indexOf(path) === index;

/**
 * The version properties a branch changes in the root pom, where the database drivers are pinned.
 * @param from sha of the commit where to start
 * @param to sha of the commit where to stop. Choose HEAD if undefined
 * @return {string[]} Property names, such as `postgresql.version`, each listed once
 */
export const changedVersionProperties = async (from: string, to = 'HEAD'): Promise<string[]> =>
  toChangedVersionProperties(await run('git', rootPomDiffArgs(from, to)));

const rootPomDiffArgs = (from: string, to: string) => pomDiffArgs('pom.xml', from, to);
const pomDiffArgs = (pom: string, from: string, to: string) => ['--no-pager', 'diff', '-U0', `${from}...${to}`, '--', `:(top)${pom}`];

const VERSION_PROPERTY_LINE = /^([+-])\s*<([A-Za-z0-9_.-]+\.version)>([^<]*)</;

// A property whose line only moved is removed and added with the same value: it did not change.
export const toChangedVersionProperties = (stdout: string): string[] => {
  const values = { '-': new Map<string, string>(), '+': new Map<string, string>() };
  stdout.split('\n').forEach((line) => {
    const match = VERSION_PROPERTY_LINE.exec(line);
    if (match) {
      values[match[1] as '-' | '+'].set(match[2], match[3]);
    }
  });
  return [...new Set([...values['-'].keys(), ...values['+'].keys()])].filter(
    (property) => values['-'].get(property) !== values['+'].get(property),
  );
};

/**
 * Whether a branch changes nothing in the root pom but version properties.
 * @param from sha of the commit where to start
 * @param to sha of the commit where to stop. Choose HEAD if undefined
 */
export const changesOnlyVersionProperties = async (from: string, to = 'HEAD'): Promise<boolean> =>
  toChangesOnlyVersionProperties(await run('git', rootPomDiffArgs(from, to)));

// The `---` and `+++` headers name the file; anything else a diff without context adds or removes is
// a line of the pom. A blank or a comment counts as a change like any other.
export const toChangesOnlyVersionProperties = (stdout: string): boolean => {
  const lines = stdout.split('\n').filter((line) => /^[+-]/.test(line) && !/^(--- |\+\+\+ )/.test(line));
  return lines.length > 0 && lines.every((line) => VERSION_PROPERTY_LINE.test(line));
};

/**
 * The version properties a branch changes in the distribution pom, where the bundled plugins are
 * pinned. Empty as soon as the branch changes anything else in that pom.
 * @param from sha of the commit where to start
 * @param to sha of the commit where to stop. Choose HEAD if undefined
 */
export const bumpedDistributionVersions = async (from: string, to = 'HEAD'): Promise<string[]> =>
  toBumpedVersions(await run('git', pomDiffArgs('gravitee-apim-distribution/pom.xml', from, to)));

export const toBumpedVersions = (stdout: string): string[] =>
  toChangesOnlyVersionProperties(stdout) ? toChangedVersionProperties(stdout) : [];

/**
 * Every tag the remote carries.
 *
 * Asked of the remote rather than of the checkout: a tag build fetches the one tag it was started
 * by, so `git tag -l` would answer with a list of one — and "nothing higher has been released" would
 * be true of every release.
 */
export const remoteTags = async (): Promise<string[]> =>
  refsUnder(await run('git', ['ls-remote', '--tags', '--refs', 'origin']), 'refs/tags/');

/**
 * The support branches the remote carries, as `<major>.<minor>.x`.
 *
 * Asked of the remote for the same reason as the tags above: a CI checkout holds the one branch it
 * was started on, so a local listing would answer that no line has been cut yet.
 */
export const remoteSupportBranches = async (): Promise<string[]> =>
  refsUnder(await run('git', ['ls-remote', '--heads', 'origin', '*.x']), 'refs/heads/').filter((branch) => SUPPORT_BRANCH.test(branch));

/**
 * The message of a tag: its own when it is annotated, the one of the commit it points to otherwise.
 *
 * Fetched before it is read: the checkout of a tag build is not guaranteed to keep the tag object,
 * and without it git answers with the commit's message, which reads as a tag that asks for nothing.
 */
export const tagMessage = async (tag: string): Promise<string> => {
  await run('git', ['fetch', '--force', 'origin', `refs/tags/${tag}:refs/tags/${tag}`]);
  return run('git', ['for-each-ref', '--format=%(contents)', `refs/tags/${tag}`]);
};

/** `<major>.<minor>.x`, the shape of a support branch. */
const SUPPORT_BRANCH = /^\d+\.\d+\.x$/;

/**
 * The ref names of one `git ls-remote` output, under `prefix`.
 *
 * Each line is `<sha>\t<ref>`, and a ref that does not sit under the prefix is dropped rather than
 * half-read: the callers ask which versions exist, and a line they cannot name is a line they must
 * not count.
 */
export const refsUnder = (stdout: string, prefix: string): string[] =>
  stdout
    .split('\n')
    .map((line) => line.split(prefix)[1]?.trim())
    .filter((ref): ref is string => !!ref);

/**
 * Runs a command and resolves its whole stdout, rejecting on a non-zero exit.
 *
 * Waiting for `close` rather than resolving on the first `data`: a pipe hands over 64 KB at a time,
 * and a wide diff arrives in several chunks. Resolving on the first one dropped every path after it
 * — silently, and always the same ones, since git sorts them.
 */
const run = (command: string, args: string[]): Promise<string> =>
  new Promise((resolve, reject) => {
    console.log(`Running "${command} ${args.join(' ')}"`);
    const child = spawn(command, args);

    let stdout = '';
    let stderr = '';
    child.stdout.on('data', (data: Buffer) => (stdout += data.toString()));
    child.stderr.on('data', (data: Buffer) => (stderr += data.toString()));
    child.on('error', reject);
    child.on('close', (code) =>
      code === 0 ? resolve(stdout) : reject(new Error(stderr.trim().length > 0 ? stderr.trim() : `${command} exited with code ${code}`)),
    );
  });
