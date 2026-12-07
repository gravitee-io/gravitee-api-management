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
import { generateCoreReleaseConfig } from '../pipeline-core-release';
import { CircleCIEnvironment } from '../circleci-environment';

const environment: CircleCIEnvironment = {
  action: 'core_release',
  baseBranch: 'master',
  branch: '',
  sha1: '784ff35ca',
  changedFiles: [],
  buildNum: '1234',
  buildId: '1234',
  graviteeioVersion: '4.13.0',
  tag: 'core_4.13.0',
  isDryRun: false,
  apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
};

describe('Core release workflow tests', () => {
  it('should publish the tag it was started by', function () {
    const result = generateCoreReleaseConfig(environment);

    const expected = fs.readFileSync('./src/pipelines/tests/resources/core-release/core-release.yml', 'utf-8');
    expect(result.stringify()).toStrictEqual(expected);
  });

  it('should commit the pin on the branch the version comes from', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();

    expect(generated).toContain('git checkout -B 4.13.x --no-track origin/4.13.x');
    expect(generated).toContain('git push origin 4.13.x');
  });

  it('should commit the pin of an AI Hub pre-release on aihub', function () {
    const generated = generateCoreReleaseConfig({
      ...environment,
      graviteeioVersion: '4.15.0-alpha.1',
      tag: 'core_4.15.0-alpha.1',
    }).stringify();

    expect(generated).toContain('git checkout -B aihub --no-track origin/aihub');
    expect(generated).toContain('git push origin aihub');
    expect(generated).not.toContain('4.15.x');
  });

  it('should keep the pin commit out of CI', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();

    expect(generated).toContain("git commit -m 'chore(distribution): pin core 4.13.0 [skip ci]'");
  });

  it('should leave nothing to review', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();

    expect(generated).not.toContain('gh pr');
    expect(generated).not.toContain('chore/pin-core');
  });

  it('should advance the pin onto the version just published', function () {
    expect(generateCoreReleaseConfig(environment).stringify()).toContain(
      '<apim.core.version>4.13.0</apim.core.version>#" gravitee-apim-distribution/pom.xml',
    );
  });

  it('should pin only after the core has been published', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();

    expect(generated).not.toMatch(/name: Pin the core\n\s+requires:\n\s+- Publish release\n/);
    expect(generated.indexOf('Pin the core')).toBeGreaterThan(generated.indexOf('Upload the release to the Azure feed'));
  });

  // The feed is immutable: a deploy failing half way would leave a version no rerun can complete.
  it('should deploy the release to a local staging directory, never to the feed', function () {
    const publishJob = generateCoreReleaseConfig(environment).stringify().split('job-publish-release:')[1].split('\n  job-')[0];

    expect(publishJob).toContain('-DaltDeploymentRepository=release-staging::file:///tmp/release-staging');
    expect(publishJob).not.toContain('pkgs.dev.azure.com');
    expect(publishJob).toMatch(/persist_to_workspace:\n\s+root: \/tmp\n\s+paths:\n\s+- release-staging/);
  });

  it('should upload the staged release in a job of its own, which a rerun resumes', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();
    const uploadJob = generated.split('job-upload-release:')[1].split('\n  job-')[0];

    expect(generated).toMatch(/name: Upload the release to the Azure feed\n\s+requires:\n\s+- Publish release/);
    expect(uploadJob.indexOf('at: /tmp')).toBeGreaterThan(-1);
    expect(uploadJob.indexOf('bash .circleci/scripts/upload-to-feed.sh')).toBeGreaterThan(uploadJob.indexOf('at: /tmp'));
    expect(uploadJob).toContain('KSM_AZURE_CLIENT_SECRET: ');
  });

  it('should upload nothing in a dry run', function () {
    const uploadJob = generateCoreReleaseConfig({ ...environment, isDryRun: true })
      .stringify()
      .split('job-upload-release:')[1]
      .split('\n  job-')[0];

    expect(uploadJob).not.toContain('upload-to-feed.sh');
  });

  // The promotion has to be a job of its own for a failure of Azure there to be rerun alone.
  it('should promote to the public view in a job of its own, once the release is uploaded', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();

    expect(generated).toMatch(/name: Promote the release to the public view\n\s+requires:\n\s+- Upload the release to the Azure feed/);
    expect(generated.split('job-publish-release:')[1].split('\n  job-')[0]).not.toContain('promote-to-view.sh');
    expect(generated.split('job-promote-release:')[1].split('\n  job-')[0]).toContain('bash .circleci/scripts/promote-to-view.sh');
  });

  it('should attach the workspace holding the Maven settings before the promotion runs', function () {
    const promoteJob = generateCoreReleaseConfig(environment).stringify().split('job-promote-release:')[1].split('\n  job-')[0];

    const attach = promoteJob.indexOf('attach_workspace');
    const promote = promoteJob.indexOf('promote-to-view.sh');

    expect(attach).toBeGreaterThanOrEqual(0);
    expect(promote).toBeGreaterThan(attach);
  });

  it('should pin without waiting for the promotion', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();

    expect(generated).toMatch(/name: Pin the core\n\s+requires:\n\s+- Upload the release to the Azure feed\n/);
  });

  it('should refuse to believe a pin edit that did not take', function () {
    const generated = generateCoreReleaseConfig(environment).stringify();

    expect(generated.indexOf('grep -q "<apim.core.version>4.13.0</apim.core.version>"')).toBeLessThan(
      generated.indexOf('git diff --quiet'),
    );
  });

  describe('when the tag asks for the distribution release to follow', () => {
    const chained: CircleCIEnvironment = { ...environment, releaseDistributionAfter: true };

    it('should prepare the distribution release', function () {
      const result = generateCoreReleaseConfig(chained);

      const expected = fs.readFileSync('./src/pipelines/tests/resources/core-release/core-release-with-distribution.yml', 'utf-8');
      expect(result.stringify()).toStrictEqual(expected);
    });

    it('should prepare it only once the core is pinned', function () {
      const generated = generateCoreReleaseConfig(chained).stringify();

      expect(generated).toMatch(/name: Tag the distribution release\n\s+requires:\n\s+- Pin the core/);
    });

    it('should release the version of the distribution pom, not the core version', function () {
      const generated = generateCoreReleaseConfig(chained).stringify();

      expect(generated).toContain('git tag 4.2.3');
      expect(generated).toContain('git push  origin 4.2.3');
    });

    // The pipeline checked out the core tag, behind the commits that reopened the branch and pinned
    // the core. Committing on top of it would push a branch that lost them.
    it('should commit on the head of the branch, where the pin has just landed', function () {
      const job = generateCoreReleaseConfig(chained).stringify().split('job-prepare-distribution-release:')[1];

      expect(job.indexOf('git checkout -B 4.13.x --no-track origin/4.13.x')).toBeGreaterThan(-1);
      expect(job.indexOf('git checkout -B 4.13.x --no-track origin/4.13.x')).toBeLessThan(job.indexOf('git commit -m "4.2.3"'));
    });

    // The version was read from the tagged tree when the pipeline started. A distribution released by
    // hand since then has moved the pom, and this would tag an existing version halfway through.
    it('should refuse a branch whose distribution pom no longer carries that version', function () {
      const generated = generateCoreReleaseConfig(chained).stringify();

      expect(generated).toContain('grep -q "<revision>4.2.3</revision>" gravitee-apim-distribution/pom.xml');
    });
  });

  it('should leave the distribution alone when the tag does not ask for it', function () {
    expect(generateCoreReleaseConfig(environment).stringify()).not.toContain('Tag the distribution release');
  });

  it('should throw when no tag started the pipeline', function () {
    expect(() => generateCoreReleaseConfig({ ...environment, tag: undefined })).toThrow(
      new Error('Core release is triggered by a tag, and no tag started this pipeline'),
    );
  });

  it('should throw when the version is missing', function () {
    expect(() => generateCoreReleaseConfig({ ...environment, graviteeioVersion: '' })).toThrow(
      new Error('Graviteeio version is not defined - Please export CI_GRAVITEEIO_VERSION environment variable'),
    );
  });
});
