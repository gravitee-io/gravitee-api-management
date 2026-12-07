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
import { generatePullRequestsConfig } from '../pipeline-pull-requests';
import { CircleCIEnvironment } from '../circleci-environment';

describe('Pull requests workflow tests', () => {
  // CI hands the base branch over as a remote ref (`origin/<base>`), as the custom-branch row does.
  it.each`
    baseBranch         | branch                          | changedFiles                                                                                                         | expectedFileName
    ${'master'}        | ${'master'}                     | ${['pom.xml']}                                                                                                       | ${'pull-requests-master.yml'}
    ${'4.1.x'}         | ${'4.1.x'}                      | ${['pom.xml']}                                                                                                       | ${'pull-requests-4-1-x.yml'}
    ${'4.1.x'}         | ${'4.1.x'}                      | ${['pom.xml']}                                                                                                       | ${'pull-requests-4-1-x-outdated.yml'}
    ${'4.0.x'}         | ${'mergify/bp/4.0.x/pr-1234'}   | ${['pom.xml']}                                                                                                       | ${'pull-requests-mergify.yml'}
    ${'master'}        | ${'APIM-1234-run-e2e'}          | ${['pom.xml']}                                                                                                       | ${'pull-requests-run-e2e.yml'}
    ${'origin/master'} | ${'APIM-1234-my-custom-branch'} | ${['.circleci/config.yml']}                                                                                          | ${'pull-requests-custom-branch.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['pom.xml']}                                                                                                       | ${'pull-requests-custom-branch-root-pom-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['helm']}                                                                                                          | ${'pull-requests-custom-branch-helm-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-console-webui']}                                                                                   | ${'pull-requests-custom-branch-console-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-gamma']}                                                                                                | ${'pull-requests-custom-branch-gamma-console-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-portal-webui']}                                                                                    | ${'pull-requests-custom-branch-portal-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-portal-webui-next']}                                                                               | ${'pull-requests-custom-branch-portal-next-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-definition']}                                                                                      | ${'pull-requests-custom-branch-backend-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-distribution']}                                                                                    | ${'pull-requests-custom-branch-backend-distribution-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-gateway']}                                                                                         | ${'pull-requests-custom-branch-backend-gateway-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-distribution/gravitee-apim-distribution-integration-tests']}                                       | ${'pull-requests-custom-branch-backend-integration-tests-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-plugin']}                                                                                          | ${'pull-requests-custom-branch-backend-plugin-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-reporter']}                                                                                        | ${'pull-requests-custom-branch-backend-reporter-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-repository']}                                                                                      | ${'pull-requests-custom-branch-backend-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-rest-api']}                                                                                        | ${'pull-requests-custom-branch-backend-rest-api-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-gateway/pom.xml']}                                                                                 | ${'pull-requests-custom-branch-backend-gateway-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-distribution/pom.xml']}                                                                            | ${'pull-requests-custom-branch-backend-distribution-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['.github/renovate.json5']}                                                                                        | ${'pull-requests-custom-branch-no-source-changes.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-console-webui/package.json']}                                                                      | ${'pull-requests-custom-branch-console-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/pom.xml']}                                           | ${'pull-requests-custom-branch-backend-reporter-es-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-gateway/gravitee-apim-gateway-services/']}                                                         | ${'pull-requests-custom-branch-backend-gateway-services-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-repository/gravitee-apim-repository-test/src/test/java/T.java']}                                   | ${'pull-requests-custom-branch-backend-repository-shared-only.yml'}
    ${'master'}        | ${'APIM-1234-my-custom-branch'} | ${['gravitee-apim-repository/gravitee-apim-repository-jdbc/src/main/resources/liquibase/changelogs/v4_15_0/01.yml']} | ${'pull-requests-custom-branch-backend-repository-jdbc-changelog-only.yml'}
  `(
    'should generate pull-requests config for branch $branchName with changedFiles $changedFiles',
    ({ baseBranch, branch, changedFiles, expectedFileName }) => {
      const result = generatePullRequestsConfig({
        action: 'pull_requests',
        apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
        baseBranch,
        branch,
        sha1: '784ff35ca',
        changedFiles: changedFiles,
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '',
        isDryRun: false,
        // 4.1.x is one of the three newest lines in the first fixture, and the fourth in the other.
        supportBranches: expectedFileName === 'pull-requests-4-1-x-outdated.yml' ? ['4.3.x', '4.2.x', '4.1.x'] : ['4.1.x', '4.0.x'],
        releasedTags: expectedFileName === 'pull-requests-4-1-x-outdated.yml' ? ['4.4.0', '4.3.0', '4.2.0', '4.1.0'] : ['4.1.0', '4.0.0'],
      });

      const expected = fs.readFileSync(`./src/pipelines/tests/resources/pull-requests/${expectedFileName}`, 'utf-8');
      expect(result.stringify()).toStrictEqual(expected);
    },
  );

  describe('jobs and steps a change skips', () => {
    const generatedFor = (environment: Partial<CircleCIEnvironment>) =>
      generatePullRequestsConfig({
        action: 'pull_requests',
        apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
        baseBranch: 'master',
        branch: 'APIM-1234-my-custom-branch',
        sha1: '784ff35ca',
        changedFiles: [],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '',
        isDryRun: false,
        ...environment,
      }).stringify();

    it.each`
      property                             | runs
      ${'gravitee-connector-http.version'} | ${false}
      ${'gravitee-node.version'}           | ${true}
    `('a bump of $property alone runs Test repository: $runs', ({ property, runs }) => {
      const generated = generatedFor({
        changedFiles: ['pom.xml'],
        changedVersionProperties: [property],
        changesOnlyVersionProperties: true,
      });

      expect(generated.includes('name: Test repository')).toBe(runs);
      expect(generated.includes('- Test repository')).toBe(runs);
      expect(generated).toContain('name: Test gateway');
    });

    it.each`
      pin            | apimVersionPath                                          | builds
      ${'published'} | ${'./src/pipelines/tests/resources/common/pom.xml'}      | ${false}
      ${'snapshot'}  | ${'./src/utils/tests/resources/snapshot-pinned/pom.xml'} | ${true}
    `('a distribution-only change on a $pin core pin builds the core: $builds', ({ apimVersionPath, builds }) => {
      const generated = generatedFor({ apimVersionPath, changedFiles: ['gravitee-apim-distribution/pom.xml'] });

      expect(generated.includes('name: Build core')).toBe(builds);
      expect(generated).toContain('name: Build distribution');
    });

    it.each`
      changedFile                                          | ui       | check    | distributions
      ${'gravitee-gamma/gravitee-gamma-module-apim/a.ts'}  | ${true}  | ${true}  | ${['rest-api']}
      ${'package.json'}                                    | ${true}  | ${true}  | ${['rest-api']}
      ${'yarn.lock'}                                       | ${true}  | ${true}  | ${['rest-api']}
      ${'gravitee-apim-webui-libs/gravitee-markdown/a.ts'} | ${true}  | ${true}  | ${['rest-api']}
      ${'gravitee-apim-distribution/pom.xml'}              | ${false} | ${true}  | ${['rest-api', 'gateway']}
      ${'gravitee-apim-rest-api/pom.xml'}                  | ${false} | ${false} | ${[]}
      ${'pom.xml'}                                         | ${false} | ${false} | ${[]}
    `(
      '$changedFile builds the Gamma UI: $ui, checks graphene: $check, persists $distributions',
      ({ changedFile, ui, check, distributions }) => {
        const generated = generatedFor({
          apimVersionPath: './src/utils/tests/resources/snapshot-pinned/pom.xml',
          changedFiles: [changedFile],
        });

        expect(generated).toContain('name: Build core');
        expect(generated.includes('-P all-modules -Dskip.ui.build=true')).toBe(!ui);
        expect(generated.includes('name: Check graphene versions')).toBe(check);
        expect(generated.includes('- Check graphene versions')).toBe(check);
        expect([...generated.matchAll(/standalone-(rest-api|gateway)\/target\/distribution/g)].map((match) => match[1])).toEqual(
          distributions,
        );
      },
    );

    it.each`
      changedFile                                         | runs
      ${'gravitee-apim-distribution/pom.xml'}             | ${true}
      ${'gravitee-gamma/gravitee-gamma-module-apim/a.ts'} | ${false}
      ${'gravitee-apim-rest-api/pom.xml'}                 | ${false}
    `('$changedFile runs the integration tests, which read the gateway distribution: $runs', ({ changedFile, runs }) => {
      const generated = generatedFor({ changedFiles: [changedFile] });

      expect(/name: Integration tests$/m.test(generated)).toBe(runs);
      expect(generated.includes('standalone-gateway/target/distribution')).toBe(runs);
    });

    it.each`
      changedFile                                          | java     | ui
      ${'gravitee-gamma/gravitee-gamma-module-apim/a.ts'}  | ${true}  | ${true}
      ${'gravitee-apim-webui-libs/gravitee-markdown/a.ts'} | ${false} | ${true}
      ${'yarn.lock'}                                       | ${false} | ${true}
      ${'gravitee-apim-rest-api/pom.xml'}                  | ${true}  | ${false}
      ${'pom.xml'}                                         | ${true}  | ${false}
    `('$changedFile runs Test gamma: $java, Test gamma UI: $ui', ({ changedFile, java, ui }) => {
      const generated = generatedFor({ changedFiles: [changedFile] });

      expect(/name: Test gamma$/m.test(generated)).toBe(java);
      expect(/name: Test gamma UI$/m.test(generated)).toBe(ui);
      // The required check waits on it.
      expect(generated.includes('- Test gamma UI')).toBe(ui);
    });

    it('a change to yarn.lock alone builds the backend without running its test suites', () => {
      const generated = generatedFor({ changedFiles: ['yarn.lock'] });

      expect(generated).toContain('name: Build backend');
      expect(generated).not.toMatch(/name: (Test (definition|gateway|rest-api|repository|plugins|reporters|gamma$)|Integration tests)/m);
    });

    it.each(['gravitee-apim-console-webui/a.ts', 'helm/values.yaml'])('%s does not build the backend', (changedFile) => {
      expect(generatedFor({ changedFiles: [changedFile] })).not.toContain('name: Build backend');
    });

    it.each(['master', '4.1.x', 'APIM-1234-run-e2e'])('%s builds and persists everything', (branch) => {
      const generated = generatedFor({
        branch,
        baseBranch: branch,
        changedFiles: branch.endsWith('e2e') ? ['gravitee-apim-rest-api/pom.xml'] : [],
        releasedTags: ['4.1.0'],
        supportBranches: ['4.1.x'],
      });

      expect(generated).not.toContain('-P all-modules -Dskip.ui.build=true');
      expect(generated).toContain('standalone-rest-api/target/distribution');
      expect(generated).toContain('standalone-gateway/target/distribution');
    });
  });

  describe('Integration tests on a bump of bundled plugins', () => {
    const integrationTestsOf = (environment: Partial<CircleCIEnvironment>) => {
      const generated = generatePullRequestsConfig({
        action: 'pull_requests',
        apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
        baseBranch: 'master',
        branch: 'APIM-1234-my-custom-branch',
        sha1: '784ff35ca',
        changedFiles: ['gravitee-apim-distribution/pom.xml'],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '',
        isDryRun: false,
        ...environment,
      }).generate();
      return (generated.jobs as Record<string, { parallelism?: number }>)['job-test-integration'];
    };

    it('runs the tests of these plugins, on one machine', () => {
      const job = integrationTestsOf({ bumpedDistributionVersions: ['gravitee-policy-jwt.version', 'gravitee-policy-oauth2.version'] });

      expect(job.parallelism).toBe(1);
      const generated = JSON.stringify(job);
      expect(generated).toContain(
        'select-integration-tests.py --classpath /tmp/test-classpath --output /tmp/selected-tests gravitee-policy-jwt.version gravitee-policy-oauth2.version',
      );
      expect(generated).toContain('cat /tmp/selected-tests | circleci tests split');
    });

    it.each(['apim.core.version', 'gravitee-apim-release-manifest-maven-plugin.version'])(
      'runs the whole suite on a bump of %s',
      (version) => {
        const job = integrationTestsOf({ bumpedDistributionVersions: [version] });

        expect(job.parallelism).toBe(3);
        const generated = JSON.stringify(job);
        expect(generated).not.toContain('select-integration-tests.py');
        expect(generated).toContain('cat all-tests | circleci tests split');
      },
    );
  });

  describe('NextGen environment deployment', () => {
    const generatedFor = (branch: string, supportBranches: string[]) =>
      generatePullRequestsConfig({
        action: 'pull_requests',
        apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
        baseBranch: branch,
        branch,
        sha1: '784ff35ca',
        changedFiles: ['pom.xml'],
        buildNum: '1234',
        buildId: '1234',
        graviteeioVersion: '',
        isDryRun: false,
        supportBranches,
        releasedTags: supportBranches.map((supportBranch) => supportBranch.replace(/\.x$/, '.0')),
      }).stringify();

    it('should deploy the newest support line on the support control plane', () => {
      const generated = generatedFor('4.14.x', ['4.14.x', '4.13.x']);

      expect(generated).toContain('name: Deploy on NextGen Integration environment');
      expect(generated).toContain('controlplane-607284.json');
      expect(generated).toContain('.appVersion = \\"4.14.x-784ff35\\"');
      expect(generated).not.toContain('controlplane-5fa78f.json');
    });

    it('should hand the support control plane over to a newly cut line', () => {
      const generated = generatedFor('4.15.x', ['4.15.x', '4.14.x', '4.13.x']);

      expect(generated).toContain('controlplane-607284.json');
      expect(generated).toContain('.appVersion = \\"4.15.x-784ff35\\"');
    });

    it('should stop deploying a support line once a newer one is cut', () => {
      const generated = generatedFor('4.14.x', ['4.15.x', '4.14.x', '4.13.x']);

      expect(generated).not.toContain('Deploy on NextGen Integration environment');
    });
  });

  describe('a push to aihub', () => {
    const generated = generatePullRequestsConfig({
      action: 'pull_requests',
      apimVersionPath: './src/pipelines/tests/resources/common/pom.xml',
      baseBranch: 'aihub',
      branch: 'aihub',
      sha1: '784ff35ca',
      changedFiles: ['pom.xml'],
      buildNum: '1234',
      buildId: '1234',
      graviteeioVersion: '',
      isDryRun: false,
      supportBranches: ['4.1.x', '4.0.x'],
      releasedTags: ['4.1.0', '4.0.0'],
    }).stringify();

    it('should publish its snapshots and images as a support branch does', () => {
      expect(generated).toContain('Publish snapshot');
      expect(generated).toContain('graviteeio.azurecr.io/apim-gateway:aihub-latest');
    });

    it('should trigger the SaaS images for aihub', () => {
      expect(generated).toContain('Trigger SaaS Chainguard Docker images creation');
      expect(generated).toContain('"branch-version":"aihub"');
    });

    it('should roll out nothing', () => {
      expect(generated).not.toContain('Deploy on Azure cluster');
      expect(generated).not.toContain('Deploy on NextGen Integration environment');
    });
  });
});
