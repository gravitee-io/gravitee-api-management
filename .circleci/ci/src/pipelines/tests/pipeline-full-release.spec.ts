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
import { generateFullReleaseConfig } from '../pipeline-full-release';

describe('Full release tests', () => {
  it('should only use << for config parameters', () => {
    // CircleCI rejects the whole config on any other `<<`, such as a bash here-string, before a job runs.
    const generated = generateFullReleaseConfig({
      action: 'full_release',
      sha1: '784ff35ca',
      changedFiles: [],
      buildNum: '1234',
      buildId: '1234',
      graviteeioVersion: '4.2.3',
      branch: '4.2.x',
      baseBranch: '4.2.x',
      isDryRun: false,
      apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
      releasedTags: ['4.2.0', '4.1.0'],
    }).stringify();

    expect(generated).not.toMatch(/(?<!\\)<<(?!\s*(parameters|pipeline)\.)/);
  });

  it('should only rehearse the Jira release in a dry run', () => {
    // A rehearsal pushed no tag, so the version it names is not released and must stay open.
    const closeStep = (isDryRun: boolean): string => {
      const generated = parse(
        generateFullReleaseConfig({
          action: 'full_release',
          sha1: '784ff35ca',
          changedFiles: [],
          buildNum: '1234',
          buildId: '1234',
          graviteeioVersion: '4.2.3',
          branch: '4.2.x',
          baseBranch: '4.2.x',
          isDryRun,
          apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
          releasedTags: ['4.2.0', '4.1.0'],
        }).stringify(),
      ) as { jobs: Record<string, { steps: { run?: { name?: string; command?: string } }[] }> };
      return generated.jobs['job-close-jira-release'].steps.find((s) => s.run?.name === 'Close the release in Jira')?.run?.command ?? '';
    };

    expect(closeStep(true)).toContain('--version=4.2.3 --dry-run');
    expect(closeStep(false)).not.toContain('--dry-run');
  });

  it('should report in the thread of the release announcement', () => {
    const generated = parse(
      generateFullReleaseConfig({
        action: 'full_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '4.2.3',
        branch: '4.2.x',
        baseBranch: '4.2.x',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
        releasedTags: ['4.2.0', '4.1.0'],
      }).stringify(),
    );
    type WorkflowJob = { name: string; requires?: string[]; thread?: string };
    type Step = { save_cache?: { key: string }; restore_cache?: { keys: string[] } };
    const workflowJobs = (Object.values(generated.workflows) as { jobs: Record<string, WorkflowJob>[] }[])
      .flatMap((w) => w.jobs)
      .map((j) => Object.values(j)[0]);
    const announcement = workflowJobs.find((j) => j.name === 'Announce release is completed');
    const jira = workflowJobs.find((j) => j.name === 'Close the release in Jira');

    expect(jira?.requires).toEqual(['Announce release is completed']);
    // The cache the Jira job restores is the one this announcement saves.
    const steps = (job: string): Step[] => generated.jobs[job].steps;
    const saved = steps('job-slack-announcement').find((s) => s.save_cache)?.save_cache?.key;
    const restored = steps('job-close-jira-release').find((s) => s.restore_cache)?.restore_cache?.keys[0];
    expect(saved?.replace('<< parameters.thread >>', announcement?.thread ?? '')).toEqual(restored);
  });

  it('should promote to the public view in a job of its own, once the release is uploaded', () => {
    const generated = parse(
      generateFullReleaseConfig({
        action: 'full_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '4.2.3',
        branch: '4.2.x',
        baseBranch: '4.2.x',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
        releasedTags: ['4.2.0', '4.1.0'],
      }).stringify(),
    );
    type WorkflowJob = { name: string; requires?: string[] };
    const workflowJobs = (Object.values(generated.workflows) as { jobs: Record<string, WorkflowJob>[] }[])
      .flatMap((w) => w.jobs)
      .map((j) => Object.values(j)[0]);
    const promotes = (job: string): boolean => JSON.stringify(generated.jobs[job]).includes('promote-to-view.sh');

    // Only a job of its own can be rerun alone after a failure of Azure.
    expect(workflowJobs.find((j) => j.name === 'Promote the release to the public view')?.requires).toEqual([
      'Upload the release to the Azure feed',
    ]);
    expect(promotes('job-promote-release')).toBe(true);
    expect(promotes('job-publish-release')).toBe(false);
  });

  // The feed is immutable: a deploy failing half way would leave a version no rerun can complete.
  it('should stage the release and upload it in a job of its own, before anything reads the feed', () => {
    const generated = parse(
      generateFullReleaseConfig({
        action: 'full_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '4.2.3',
        branch: '4.2.x',
        baseBranch: '4.2.x',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
        releasedTags: ['4.2.0', '4.1.0'],
      }).stringify(),
    );
    type WorkflowJob = { name: string; requires?: string[] };
    const workflowJobs = (Object.values(generated.workflows) as { jobs: Record<string, WorkflowJob>[] }[])
      .flatMap((w) => w.jobs)
      .map((j) => Object.values(j)[0]);
    const requires = (name: string): string[] => workflowJobs.find((j) => j.name === name)?.requires ?? [];
    const publish = JSON.stringify(generated.jobs['job-publish-release']);

    expect(publish).toContain('-DaltDeploymentRepository=release-staging::file:///tmp/release-staging');
    expect(publish).not.toContain('pkgs.dev.azure.com');
    expect(JSON.stringify(generated.jobs['job-upload-release'])).toContain('bash .circleci/scripts/upload-to-feed.sh');
    expect(requires('Upload the release to the Azure feed')).toEqual(['Publish release']);
    // The docs pipeline resolves the jars from the feed.
    expect(requires('Trigger APIM API docs ingestion')).toEqual(['Upload the release to the Azure feed']);
    expect(requires('Announce release is completed')).toContain('Upload the release to the Azure feed');
    expect(requires('Announce release is completed')).not.toContain('Publish release');
  });

  it('should attach the workspace holding the Maven settings before the promotion runs', () => {
    const generated = parse(
      generateFullReleaseConfig({
        action: 'full_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '4.2.3',
        branch: '4.2.x',
        baseBranch: '4.2.x',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
        releasedTags: ['4.2.0', '4.1.0'],
      }).stringify(),
    );
    const steps: unknown[] = generated.jobs['job-promote-release'].steps;

    const attach = steps.findIndex((step) => JSON.stringify(step).includes('attach_workspace'));
    const promote = steps.findIndex((step) => JSON.stringify(step).includes('promote-to-view.sh'));

    expect(attach).toBeGreaterThanOrEqual(0);
    expect(promote).toBeGreaterThan(attach);
  });

  it.each`
    baseBranch | branch            | isDryRun | dockerTagAsLatest | graviteeioVersion   | apimVersionPath                                              | expectedResult
    ${'4.2.x'} | ${'4.2.x'}        | ${true}  | ${false}          | ${'4.2.0'}          | ${'./src/pipelines/tests/resources/common/pom-snapshot.xml'} | ${'release-4-2-0-dry-run.yml'}
    ${'4.2.x'} | ${'4.2.x'}        | ${false} | ${false}          | ${'4.2.0'}          | ${'./src/pipelines/tests/resources/common/pom-snapshot.xml'} | ${'release-4-2-0-no-dry-run.yml'}
    ${'4.2.x'} | ${'4.2.x'}        | ${false} | ${true}           | ${'4.2.0'}          | ${'./src/pipelines/tests/resources/common/pom-snapshot.xml'} | ${'release-4-2-0-latest.yml'}
    ${'4.2.x'} | ${'4.2.x'}        | ${false} | ${false}          | ${'4.2.0-alpha.1'}  | ${'./src/pipelines/tests/resources/common/pom-alpha.xml'}    | ${'release-4-2-0-alpha.yml'}
    ${'4.2.x'} | ${'hotfix/4.2.0'} | ${false} | ${false}          | ${'4.2.0-hotfix.1'} | ${'./src/pipelines/tests/resources/common/pom-hotfix.xml'}   | ${'release-4-2-0-hotfix.yml'}
  `(
    'should build full release config on $branch with dry run $isDryRun, is latest $dockerTagAsLatest and version $graviteeioVersion',
    ({ baseBranch, branch, isDryRun, dockerTagAsLatest, graviteeioVersion, apimVersionPath, expectedResult }) => {
      const result = generateFullReleaseConfig({
        action: 'full_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        apimVersionPath,
        graviteeioVersion,
        baseBranch,
        branch,
        isDryRun,
        dockerTagAsLatest,
        releasedTags: ['4.2.0', '4.1.0'],
      });

      const expected = fs.readFileSync(`./src/pipelines/tests/resources/full-release/${expectedResult}`, 'utf-8');
      expect(result.stringify()).toStrictEqual(expected);
    },
  );

  describe('Aikido scan', () => {
    const releaseConfigOf = (version: string): string =>
      generateFullReleaseConfig({
        action: 'full_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: version,
        branch: '4.2.x',
        baseBranch: '4.2.x',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
        releasedTags: ['4.2.0', '4.1.0'],
      }).stringify();

    const scannedImagesOf = (version: string): string[] =>
      (releaseConfigOf(version).match(/IMAGES="\n([\s\S]*?)\n\s*"/)?.[1] ?? '').trim().split(/\s+/);

    it('should scan the minor version tag of a release', () => {
      expect(scannedImagesOf('4.2.3')).toStrictEqual([
        'graviteeio/apim-portal-ui:4.2',
        'graviteeio/apim-management-ui:4.2',
        'graviteeio/gamma-ui:4.2',
        'graviteeio/apim-management-api:4.2-debian',
        'graviteeio/apim-gateway:4.2-debian',
      ]);
    });

    it('should scan the full tag of a hotfix, which has no minor version tag', () => {
      expect(scannedImagesOf('4.2.0-hotfix.1')).toStrictEqual([
        'graviteeio/apim-portal-ui:4.2.0-hotfix.1',
        'graviteeio/apim-management-ui:4.2.0-hotfix.1',
        'graviteeio/gamma-ui:4.2.0-hotfix.1',
        'graviteeio/apim-management-api:4.2.0-hotfix.1-debian',
        'graviteeio/apim-gateway:4.2.0-hotfix.1-debian',
      ]);
    });

    it.each(['4.2.0-alpha.1', '4.2.0-beta.1'])('should not scan the pre-release %s', (version) => {
      expect(releaseConfigOf(version)).not.toContain('aikido');
    });
  });

  it('should build full release config from any branch (not only support branches)', () => {
    const result = generateFullReleaseConfig({
      action: 'full_release',
      sha1: '784ff35ca',
      changedFiles: [],
      buildNum: '1234',
      buildId: '1234',
      graviteeioVersion: '4.1.0',
      branch: 'apim-1234-dev',
      baseBranch: 'master',
      isDryRun: false,
      apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
      releasedTags: ['4.2.0', '4.1.0'],
    });

    const stringified = result.stringify();
    expect(stringified).toContain('full_release');
    // The version bump commit is pushed to the very branch that triggered the release.
    expect(stringified).toContain('apim-1234-dev');
  });

  describe('SaaS triggers', () => {
    // The line comes from the version, since a release can be started from any branch.
    const releaseConfigOf = (version: string, releasedTags: string[]): string =>
      generateFullReleaseConfig({
        action: 'full_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: version,
        branch: 'apim-1234-dev',
        baseBranch: 'master',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
        releasedTags,
      }).stringify();

    it('should trigger the SaaS pipeline for the debian flavor alone, on one of the three newest lines', () => {
      const generated = releaseConfigOf('4.2.3', ['4.2.0', '4.1.0']);

      expect(generated.match(/os-distribution/g)).toHaveLength(1);
      expect(generated).toContain('"os-distribution":"debian"');
      expect(generated).toContain('name: Trigger SaaS Docker images creation');
    });

    it('should neither trigger nor wait on the SaaS pipelines for an older line', () => {
      expect(releaseConfigOf('4.1.5', ['4.4.0', '4.3.0', '4.2.0', '4.1.0'])).not.toContain('SaaS');
    });

    it('should keep triggering the SaaS pipeline for a line while the newer one has a branch but no release', () => {
      expect(releaseConfigOf('4.1.5', ['4.3.0', '4.2.0', '4.1.0'])).toContain('name: Trigger SaaS Docker images creation');
    });

    it('should trigger the SaaS pipeline for the first release of a line, before its tag exists', () => {
      expect(releaseConfigOf('4.3.0', ['4.2.0', '4.1.0'])).toContain('name: Trigger SaaS Docker images creation');
    });
  });
});
