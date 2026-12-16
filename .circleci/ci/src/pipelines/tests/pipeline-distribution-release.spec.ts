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
import { generateDistributionReleaseConfig } from '../pipeline-distribution-release';

describe('Distribution release tests', () => {
  const guardOf = (version: string) =>
    generateDistributionReleaseConfig({
      action: 'distribution_release',
      baseBranch: 'master',
      branch: '',
      sha1: '784ff35ca',
      changedFiles: [],
      buildNum: '1234',
      buildId: '1234',
      graviteeioVersion: version,
      tag: version,
      isDryRun: false,
      apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
      releasedTags: ['4.13.0', '4.12.0'],
    }).stringify();

  it('should only use << for config parameters', () => {
    // CircleCI rejects the whole config on any other `<<`, such as a bash here-string, before a job runs.
    expect(guardOf('4.12.16')).not.toMatch(/(?<!\\)<<(?!\s*(parameters|pipeline)\.)/);
  });

  describe('an AI Hub pre-release', () => {
    const aihub = guardOf('4.15.0-alpha.1');

    it('should trigger the SaaS images for aihub', () => {
      expect(aihub).toContain('Trigger SaaS Chainguard Docker images creation');
      expect(aihub).toContain('"branch-version":"aihub"');
    });

    it('should open no release note pull request', () => {
      expect(aihub).not.toContain('Create release note pull request');
      expect(guardOf('4.13.1')).toContain('Create release note pull request');
    });

    it('should not trigger the API docs ingestion', () => {
      expect(aihub).not.toContain('Trigger APIM API docs ingestion');
      expect(guardOf('4.13.1')).toContain('Trigger APIM API docs ingestion');
    });
  });

  it('should refuse a core pin that is a SNAPSHOT', () => {
    expect(guardOf('4.12.16')).toContain('A release cannot assemble a SNAPSHOT core');
  });

  it('should refuse a core pin from another version line', () => {
    // The pin may trail by patches, so the comparison is on the line rather than on the version.
    expect(guardOf('4.12.16')).toContain('"${PIN_BASE%.*}" != "4.12"');
  });

  /** Where a step sits in a job of the generated config: a reused command by name, a run by its name. */
  const stepIndex = (version: string, jobName: string, step: string): number => {
    const steps: unknown[] = parse(guardOf(version)).jobs[jobName].steps;
    return steps.findIndex(
      (s) => s === step || (typeof s === 'object' && s !== null && (s as { run?: { name?: string } }).run?.name?.startsWith(step)),
    );
  };

  it('should check the pin before anything is built', () => {
    // Behind the core build it fired roughly half an hour into the release, and a mispinned
    // release is the expected first outcome after a code freeze.
    const job = 'job-backend-build-and-publish-on-download-website';
    const guard = stepIndex('4.12.16', job, 'cmd-check-distribution-core-pin');

    expect(guard).toBeGreaterThanOrEqual(0);
    expect(guard).toBeLessThan(stepIndex('4.12.16', job, 'Maven build APIM distribution'));
  });

  it('should check the pin before the distribution resources are deployed', () => {
    // The deploy runs beside the backend job, not after it, and the feed keeps a version for good:
    // a refusal there would come too late.
    const job = 'job-deploy-distribution-resources';
    const guard = stepIndex('4.12.16', job, 'cmd-check-distribution-core-pin');

    expect(guard).toBeGreaterThanOrEqual(0);
    expect(guard).toBeLessThan(stepIndex('4.12.16', job, 'Maven deploy the distribution resources'));
  });

  it('should stage the distribution resources and upload them in a job of its own', () => {
    // The feed is immutable: a deploy failing half way would leave a version no rerun can complete.
    const generated = guardOf('4.12.16');
    const deployJob = generated.split('job-deploy-distribution-resources:')[1].split('\n  job-')[0];
    const uploadJob = generated.split('job-upload-release:')[1].split('\n  job-')[0];

    expect(deployJob).toContain('-DaltDeploymentRepository=release-staging::file:///tmp/release-staging');
    expect(deployJob).not.toContain('pkgs.dev.azure.com');
    expect(uploadJob).toContain('bash .circleci/scripts/upload-to-feed.sh');
    expect(generated).toMatch(
      /name: Upload the distribution resources to the Azure feed\n\s+requires:\n\s+- Deploy the distribution resources to a staging directory/,
    );
    expect(generated).toMatch(/requires:\n(\s+- .*\n)*\s+- Upload the distribution resources to the Azure feed\n/);
  });

  it('should assemble the pinned core instead of building one', () => {
    const generated = guardOf('4.12.16');

    expect(generated).not.toContain('-P all-modules,gio-release clean install');
    expect(generated).toContain('Maven build APIM distribution');
  });

  it('should take the `-SNAPSHOT` off the distribution pom alone', () => {
    // The root pom was de-SNAPSHOTted for the core build, which this lane no longer runs.
    expect(guardOf('4.12.16').match(/versions:set/g)).toHaveLength(1);
  });

  it('should take the line from a qualified version too', () => {
    expect(guardOf('4.13.0-alpha.1')).toContain('"${PIN_BASE%.*}" != "4.13"');
  });

  it('should only rehearse the Jira release in a dry run', () => {
    // A rehearsal pushed no tag, so the version it names is not released and must stay open.
    const closeStep = (isDryRun: boolean) =>
      parse(
        generateDistributionReleaseConfig({
          action: 'distribution_release',
          baseBranch: '4.13.x',
          branch: '',
          sha1: '784ff35ca',
          changedFiles: [],
          buildNum: '1234',
          buildId: '1234',
          graviteeioVersion: '4.13.14',
          tag: '4.13.14',
          isDryRun,
          apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
          releasedTags: ['4.13.13', '4.12.16'],
        }).stringify(),
      ).jobs['job-close-jira-release'].steps.find((s: { run?: { name?: string } }) => s.run?.name === 'Close the release in Jira').run
        .command;

    expect(closeStep(true)).toContain('--version=4.13.14 --dry-run');
    expect(closeStep(false)).not.toContain('--dry-run');
  });

  it('should report in the thread of the release announcement', () => {
    const generated = parse(
      generateDistributionReleaseConfig({
        action: 'distribution_release',
        baseBranch: '4.13.x',
        branch: '',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '4.13.14',
        tag: '4.13.14',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
        releasedTags: ['4.13.13', '4.12.16'],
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

  it.each`
    baseBranch | isDryRun | dockerTagAsLatest | graviteeioVersion   | apimVersionPath                                              | expectedResult
    ${'4.2.x'} | ${true}  | ${false}          | ${'4.2.0'}          | ${'./src/pipelines/tests/resources/common/pom-snapshot.xml'} | ${'release-4-2-0-dry-run.yml'}
    ${'4.2.x'} | ${false} | ${false}          | ${'4.2.0'}          | ${'./src/pipelines/tests/resources/common/pom-snapshot.xml'} | ${'release-4-2-0-no-dry-run.yml'}
    ${'4.2.x'} | ${false} | ${true}           | ${'4.2.0'}          | ${'./src/pipelines/tests/resources/common/pom-snapshot.xml'} | ${'release-4-2-0-latest.yml'}
    ${'4.2.x'} | ${false} | ${false}          | ${'4.2.0-alpha.1'}  | ${'./src/pipelines/tests/resources/common/pom-alpha.xml'}    | ${'release-4-2-0-alpha.yml'}
    ${'4.2.x'} | ${false} | ${false}          | ${'4.2.0-hotfix.1'} | ${'./src/pipelines/tests/resources/common/pom-hotfix.xml'}   | ${'release-4-2-0-hotfix.yml'}
  `(
    'should build the distribution release config with dry run $isDryRun, is latest $dockerTagAsLatest and version $graviteeioVersion',
    ({ baseBranch, isDryRun, dockerTagAsLatest, graviteeioVersion, apimVersionPath, expectedResult }) => {
      const result = generateDistributionReleaseConfig({
        action: 'distribution_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        apimVersionPath,
        graviteeioVersion,
        tag: graviteeioVersion,
        baseBranch,
        branch: '',
        isDryRun,
        dockerTagAsLatest,
        releasedTags: ['4.2.0', '4.1.0'],
      });

      const expected = fs.readFileSync(`./src/pipelines/tests/resources/distribution-release/${expectedResult}`, 'utf-8');
      expect(result.stringify()).toStrictEqual(expected);
    },
  );

  describe('Aikido scan', () => {
    const releaseConfigOf = (version: string): string =>
      generateDistributionReleaseConfig({
        action: 'distribution_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: version,
        tag: version,
        branch: '',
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

  // The specs live in the core's jars, the site publishes them under the product's number. Sent one
  // version, the docs pipeline looks up a jar that will never exist.
  it('should send the docs site the pin to fetch and the release to publish under', () => {
    const generated = generateDistributionReleaseConfig({
      action: 'distribution_release',
      sha1: '784ff35ca',
      changedFiles: [],
      buildNum: '1234',
      buildId: '1234',
      graviteeioVersion: '4.2.3',
      tag: '4.2.3',
      branch: '',
      baseBranch: '4.2.x',
      isDryRun: false,
      apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
      releasedTags: ['4.2.0', '4.1.0'],
    }).stringify();

    expect(generated).toContain('"version":"4.2.3", "core_version":"4.2.0"');
  });

  it('should derive the support line, since a tag build carries no branch', () => {
    const result = generateDistributionReleaseConfig({
      action: 'distribution_release',
      sha1: '784ff35ca',
      changedFiles: [],
      buildNum: '1234',
      buildId: '1234',
      graviteeioVersion: '4.1.0',
      tag: '4.1.0',
      branch: '',
      baseBranch: 'master',
      isDryRun: false,
      apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
      releasedTags: ['4.2.0', '4.1.0'],
    });

    const stringified = result.stringify();
    expect(stringified).toContain('distribution_release');
    // What the SaaS trigger sends onward as a directory name. An empty one lands in a folder with
    // no Dockerfile, and the prod image builds fail — taking the rest of the lane with them.
    expect(stringified).toContain('"branch-version":"4.1.x"');
  });

  describe('SaaS triggers', () => {
    const releaseConfigOf = (version: string, releasedTags: string[]): string =>
      generateDistributionReleaseConfig({
        action: 'distribution_release',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: version,
        tag: version,
        branch: '',
        baseBranch: 'master',
        isDryRun: false,
        apimVersionPath: './src/pipelines/tests/resources/common/pom-snapshot.xml',
        releasedTags,
      }).stringify();

    it('should trigger the SaaS pipeline for the chainguard flavor alone, on one of the three newest lines', () => {
      const generated = releaseConfigOf('4.2.3', ['4.2.0', '4.1.0']);

      expect(generated.match(/os-distribution/g)).toHaveLength(1);
      expect(generated).toContain('"os-distribution":"chainguard"');
      expect(generated).toContain('name: Trigger SaaS Chainguard Docker images creation');
    });

    it('should neither trigger nor wait on the SaaS pipelines for an older line', () => {
      expect(releaseConfigOf('4.1.5', ['4.4.0', '4.3.0', '4.2.0', '4.1.0'])).not.toContain('SaaS');
    });

    it('should keep triggering the SaaS pipeline for a line while the newer one has a branch but no release', () => {
      expect(releaseConfigOf('4.1.5', ['4.3.0', '4.2.0', '4.1.0', 'core_4.4.0'])).toContain(
        'name: Trigger SaaS Chainguard Docker images creation',
      );
    });
  });
});
