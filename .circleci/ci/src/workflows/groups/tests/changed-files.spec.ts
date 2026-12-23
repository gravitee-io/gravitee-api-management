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
import {
  assemblesPinnedCore,
  bumpedPluginVersions,
  changedModules,
  shouldBuildAll,
  shouldBuildAllFront,
  shouldBuildBackend,
  shouldBuildConsole,
  shouldBuildGammaUI,
  shouldBuildHelm,
  shouldBuildPortal,
  shouldBuildPortalNext,
  shouldBuildWebuiLibs,
  shouldCheckAllFormatting,
  shouldCheckGrapheneVersions,
  shouldTestDefinition,
  shouldTestGamma,
  shouldTestGateway,
  shouldTestIntegrationTests,
  shouldTestJdbcMatrix,
  shouldTestJdbcStrictPrimaryKey,
  shouldTestMongoMatrix,
  shouldTestPlugin,
  shouldTestRedisMatrix,
  shouldTestReporter,
  shouldTestRepository,
  shouldTestRestApi,
  shouldTestSearchMatrix,
} from '../changed-files';

describe('assemblesPinnedCore', () => {
  it('assembles the pin when only the distribution changed', () => {
    expect(assemblesPinnedCore(['gravitee-apim-distribution'])).toBe(true);
  });

  it('accepts a nested path', () => {
    expect(assemblesPinnedCore(['gravitee-apim-distribution/pom.xml'])).toBe(true);
  });

  it('assembles the branch core as soon as anything outside the distribution changed', () => {
    expect(assemblesPinnedCore(['gravitee-apim-distribution/pom.xml', 'gravitee-apim-gateway/pom.xml'])).toBe(false);
  });

  it('assembles the branch core when the changed files are unknown', () => {
    // A master or support-branch build: index.ts hands over an empty list rather than a diff, and
    // `every` on an empty array would otherwise say the change is distribution-only.
    expect(assemblesPinnedCore([])).toBe(false);
  });

  it('does not mistake a sibling path for the distribution', () => {
    expect(assemblesPinnedCore(['gravitee-apim-distribution-something/pom.xml'])).toBe(false);
  });
});

describe('bumpedPluginVersions', () => {
  const bump = {
    action: 'pull_requests',
    changedFiles: ['gravitee-apim-distribution/pom.xml'],
    bumpedDistributionVersions: ['gravitee-policy-jwt.version', 'gravitee-policy-oauth2.version'],
  };

  it('names the plugins of a pull request that only bumps them', () => {
    expect(bumpedPluginVersions(bump)).toEqual(['gravitee-policy-jwt.version', 'gravitee-policy-oauth2.version']);
  });

  it.each([
    ['another file changes', { changedFiles: ['gravitee-apim-distribution/pom.xml', 'gravitee-apim-distribution/LICENSE.txt'] }],
    ['the distribution pom changes in another way', { bumpedDistributionVersions: [] }],
    ['the core is bumped too', { bumpedDistributionVersions: ['gravitee-policy-jwt.version', 'apim.core.version'] }],
    ['every suite uses the plugin', { bumpedDistributionVersions: ['gravitee-connector-http.version'] }],
    ['a build plugin is bumped', { bumpedDistributionVersions: ['gravitee-apim-release-manifest-maven-plugin.version'] }],
    ['the suite is asked for by hand', { action: 'integration_tests' }],
  ])('asks for the whole suite when %s', (_, change) => {
    expect(bumpedPluginVersions({ ...bump, ...change })).toEqual([]);
  });
});

// What production hands over: the full path of every changed file, as `git diff --name-only` prints it.
describe('predicates on full paths', () => {
  const gatewayServices = 'gravitee-apim-gateway/gravitee-apim-gateway-services/gravitee-apim-gateway-services-debug/src/main/java/A.java';
  const gatewayCore = 'gravitee-apim-gateway/gravitee-apim-gateway-core/src/main/java/B.java';
  const reporterEs = 'gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/src/test/java/IndexTemplateTest.java';
  const reporterCommon = 'gravitee-apim-reporter/gravitee-apim-reporter-common/src/main/java/C.java';
  const reporterFile = 'gravitee-apim-reporter/gravitee-apim-reporter-file/src/main/java/D.java';

  describe('Test plugins', () => {
    it('is not woken by the gateway services, which no plugin test reaches', () => {
      expect(shouldTestPlugin([gatewayServices])).toBe(false);
    });

    it('is still woken by the rest of the gateway', () => {
      expect(shouldTestPlugin([gatewayCore])).toBe(true);
    });

    it('is woken as soon as one file is outside the gateway services', () => {
      expect(shouldTestPlugin([gatewayServices, gatewayCore])).toBe(true);
    });

    it('leaves the gateway tests themselves running on a services change', () => {
      expect(shouldTestGateway([gatewayServices])).toBe(true);
    });
  });

  describe('Test repository', () => {
    it.each([reporterEs, reporterCommon])('is woken by %s, which it takes at test scope', (file) => {
      expect(shouldTestRepository([file])).toBe(true);
    });

    it('is not woken by another reporter module', () => {
      expect(shouldTestRepository([reporterFile])).toBe(false);
    });

    describe('on a root pom change', () => {
      const bumps = (...changedVersionProperties: string[]) => ({ changedVersionProperties, changesOnlyVersionProperties: true });

      it('is left alone by versions no repository module resolves', () => {
        expect(shouldTestRepository(['pom.xml'], bumps('gravitee-connector-http.version', 'kafka.version'))).toBe(false);
      });

      it.each(['gravitee-node.version', 'gravitee-kubernetes.version', 'mongo.version', 'some-new-library.version'])(
        'is woken by %s, even next to a version it does not resolve',
        (property) => {
          expect(shouldTestRepository(['pom.xml'], bumps('gravitee-connector-http.version', property))).toBe(true);
        },
      );

      it('is woken when the pom changes beyond its versions, or when that is unknown', () => {
        const changedVersionProperties = ['gravitee-connector-http.version'];
        expect(shouldTestRepository(['pom.xml'], { changedVersionProperties, changesOnlyVersionProperties: false })).toBe(true);
        expect(shouldTestRepository(['pom.xml'], { changedVersionProperties })).toBe(true);
        expect(shouldTestRepository(['pom.xml'])).toBe(true);
      });

      it('is still woken by the other files of the change', () => {
        const harmless = bumps('gravitee-connector-http.version');
        expect(shouldTestRepository(['pom.xml', 'gravitee-apim-bom/pom.xml'], harmless)).toBe(true);
        expect(shouldTestRepository(['pom.xml', 'gravitee-apim-repository/pom.xml'], harmless)).toBe(true);
        expect(shouldTestRepository(['pom.xml', 'gravitee-apim-gateway/pom.xml'], harmless)).toBe(false);
      });
    });

    it('still wakes the reporter tests', () => {
      expect(shouldTestReporter([reporterEs])).toBe(true);
    });
  });

  describe('a nested file does not stand for the repository root', () => {
    it.each([
      ['a nested package.json', 'gravitee-apim-console-webui/package.json'],
      ['a nested .gitignore', 'gravitee-apim-gateway/.gitignore'],
      ['a nested pom.xml', 'gravitee-apim-gateway/pom.xml'],
      ['a nested .prettierrc', 'gravitee-apim-console-webui/.prettierrc'],
    ])('%s does not build everything', (_, file) => {
      expect(shouldBuildAll([file])).toBe(false);
      expect(shouldBuildAllFront([file])).toBe(false);
    });

    it.each(['pom.xml', '.gitignore', '.prettierrc', '.circleci/config.yml'])('the root %s still builds everything', (file) => {
      expect(shouldBuildAll([file])).toBe(true);
    });

    it('a path that merely contains a module name does not wake it', () => {
      expect(shouldBuildHelm(['gravitee-apim-rest-api/src/docs/helm-notes.md'])).toBe(false);
    });
  });

  describe('the frontend projects', () => {
    const frontend = { shouldBuildConsole, shouldBuildPortal, shouldBuildPortalNext, shouldBuildWebuiLibs };
    const answers = (file: string) => Object.values(frontend).map((predicate) => predicate([file]));

    it.each([
      'package.json',
      'yarn.lock',
      'nx.json',
      'tsconfig.base.json',
      'eslint-angular-base.js',
      '.yarnrc.yml',
      '.yarn/patches/swagger-ui.patch',
      '.nvmrc',
      '.gitignore',
      '.prettierrc',
      '.circleci/config.yml',
      '.circleci/ci/package.json',
      '.circleci/ci/src/config/index.ts',
      '.circleci/ci/src/commands/cmd-workspace-install.ts',
      '.circleci/ci/src/jobs/frontend/job-webui-lint-test.ts',
      '.circleci/ci/src/jobs/job-sonarcloud-analysis.ts',
      '.circleci/ci/src/workflows/workflow-pull-requests.ts',
      '.circleci/ci/src/workflows/groups/changed-files.ts',
    ])('are all woken by %s', (file) => {
      expect(answers(file)).toEqual([true, true, true, true]);
    });

    it('are left alone by the root pom, Gamma included', () => {
      expect(answers('pom.xml')).toEqual([false, false, false, false]);
      expect(shouldBuildBackend(['pom.xml'])).toBe(true);
      expect(shouldBuildGammaUI(['pom.xml'])).toBe(false);
    });

    it.each([
      '.circleci/ci/src/jobs/backend/job-build-backend.ts',
      '.circleci/ci/src/jobs/helm/job-test-apim-charts.ts',
      '.circleci/ci/src/jobs/test-container/job-jdbc-test-container.ts',
      '.circleci/ci/src/workflows/workflow-core-release.ts',
      '.circleci/ci/src/workflows/workflow-prepare-distribution-release.ts',
      '.circleci/ci/src/utils/tests/git.spec.ts',
      '.circleci/ci/src/pipelines/tests/resources/nightly/nightly.yml',
    ])('are left alone by %s, which still wakes the backend and Gamma', (file) => {
      expect(answers(file)).toEqual([false, false, false, false]);
      expect(shouldBuildBackend([file])).toBe(true);
      expect(shouldBuildGammaUI([file])).toBe(true);
    });

    it('are woken as soon as one file is theirs', () => {
      expect(shouldBuildConsole(['pom.xml', 'gravitee-apim-console-webui/src/a.ts'])).toBe(true);
      expect(shouldBuildPortal(['pom.xml', 'gravitee-apim-console-webui/src/a.ts'])).toBe(false);
    });
  });

  describe('the Gamma UI and the graphene check', () => {
    it.each([
      ['gravitee-gamma/gravitee-gamma-module-apim/src/main/ui/a.ts', true, true],
      ['gravitee-apim-webui-libs/gravitee-markdown/src/a.ts', true, true],
      ['yarn.lock', true, true],
      ['.circleci/ci/src/jobs/backend/job-build-backend.ts', true, true],
      ['gravitee-apim-distribution/pom.xml', false, true],
      ['pom.xml', false, false],
      ['gravitee-apim-rest-api/pom.xml', false, false],
      ['gravitee-apim-console-webui/src/a.ts', false, false],
    ])('%s builds the UI: %s, checks graphene: %s', (file, buildsUi, checksGraphene) => {
      expect(shouldBuildGammaUI([file])).toBe(buildsUi);
      expect(shouldCheckGrapheneVersions([file])).toBe(checksGraphene);
    });
  });

  // Every other predicate answers per module, so what it returns for full paths
  // must be what it returned when only the first segment reached it.
  describe('matches the answer for the module directory alone', () => {
    const predicates = {
      shouldBuildAll,
      shouldBuildAllFront,
      shouldBuildBackend,
      shouldBuildConsole,
      shouldBuildHelm,
      shouldBuildPortal,
      shouldBuildPortalNext,
      shouldBuildWebuiLibs,
      shouldCheckGrapheneVersions,
      shouldTestDefinition,
      shouldTestGamma,
      shouldTestGateway,
      shouldTestIntegrationTests,
      shouldTestReporter,
      shouldTestRestApi,
    };
    const samples = [
      ['pom.xml'],
      ['.circleci/ci/src/a.ts'],
      ['gravitee-apim-definition/gravitee-apim-definition-model/src/A.java'],
      ['gravitee-apim-rest-api/gravitee-apim-rest-api-service/pom.xml'],
      ['gravitee-apim-console-webui/package.json', 'gravitee-apim-webui-libs/gravitee-apim-webui-libs-x/src/a.ts'],
      ['gravitee-apim-portal-webui-next/src/a.ts'],
      ['gravitee-apim-distribution/pom.xml'],
      ['gravitee-gamma/gravitee-gamma-console/src/a.ts'],
      ['helm/values.yaml', 'README.md'],
      [gatewayServices, reporterEs],
    ];

    it.each(Object.entries(predicates))('%s', (_, predicate) => {
      samples.forEach((files) => {
        expect(predicate(files)).toBe(predicate(changedModules(files)));
      });
    });
  });
});

describe('repository matrices on pull requests', () => {
  const repository = (module: string, file: string) => `gravitee-apim-repository/gravitee-apim-repository-${module}/${file}`;
  const jdbcCode = repository('jdbc', 'src/main/java/io/gravitee/repository/jdbc/management/JdbcTokenRepository.java');
  const jdbcChangelog = repository('jdbc', 'src/main/resources/liquibase/changelogs/v4_15_0/01_token.yml');
  const sharedTest = repository('test', 'src/test/java/io/gravitee/repository/management/TokenRepositoryTest.java');
  const sharedFixture = repository('test', 'src/test/resources/data/token-tests/tokens.json');
  const repositoryApi = repository('api', 'src/main/java/io/gravitee/repository/management/api/TokenRepository.java');
  const matrixDefinition = '.circleci/ci/src/workflows/groups/repository-matrices.ts';
  const testContainerJob = '.circleci/ci/src/jobs/test-container/job-jdbc-test-container.ts';

  const matrices: Record<string, (changedFiles: string[], changedVersionProperties?: string[]) => boolean> = {
    shouldTestJdbcMatrix,
    shouldTestMongoMatrix,
    shouldTestSearchMatrix,
    shouldTestRedisMatrix,
  };

  it.each`
    files                                                                                                  | woken
    ${[jdbcCode]}                                                                                          | ${['shouldTestJdbcMatrix']}
    ${[jdbcChangelog]}                                                                                     | ${['shouldTestJdbcMatrix']}
    ${[repository('mongodb', 'src/main/java/M.java')]}                                                     | ${['shouldTestMongoMatrix']}
    ${[repository('elasticsearch', 'src/main/java/E.java')]}                                               | ${['shouldTestSearchMatrix']}
    ${['gravitee-apim-reporter/gravitee-apim-reporter-common/src/main/resources/es8x/index-template.ftl']} | ${['shouldTestSearchMatrix']}
    ${['gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/pom.xml']}                             | ${['shouldTestSearchMatrix']}
    ${[repository('redis', 'src/main/java/R.java')]}                                                       | ${['shouldTestRedisMatrix']}
    ${[sharedTest]}                                                                                        | ${Object.keys(matrices)}
    ${[sharedFixture]}                                                                                     | ${Object.keys(matrices)}
    ${[repositoryApi]}                                                                                     | ${Object.keys(matrices)}
    ${['gravitee-apim-repository/pom.xml']}                                                                | ${Object.keys(matrices)}
    ${[matrixDefinition]}                                                                                  | ${Object.keys(matrices)}
    ${[testContainerJob]}                                                                                  | ${Object.keys(matrices)}
    ${[repository('noop', 'src/main/java/N.java'), repository('hazelcast', 'pom.xml')]}                    | ${[]}
    ${['gravitee-apim-rest-api/gravitee-apim-rest-api-service/src/main/java/TokenServiceImpl.java']}       | ${[]}
    ${['gravitee-apim-definition/gravitee-apim-definition-model/src/A.java']}                              | ${[]}
    ${['gravitee-apim-reporter/gravitee-apim-reporter-file/src/main/java/D.java']}                         | ${[]}
    ${['pom.xml', '.circleci/ci/src/a.ts']}                                                                | ${[]}
    ${['gravitee-apim-repository']}                                                                        | ${[]}
  `('$files wakes $woken', ({ files, woken }) => {
    Object.entries(matrices).forEach(([predicate, matrix]) => {
      expect([predicate, matrix(files)]).toEqual([predicate, woken.includes(predicate)]);
    });
  });

  it.each`
    property                                   | woken
    ${'postgresql.version'}                    | ${'shouldTestJdbcMatrix'}
    ${'mariadb-java-client.version'}           | ${'shouldTestJdbcMatrix'}
    ${'mssql-jdbc.version'}                    | ${'shouldTestJdbcMatrix'}
    ${'mongo.version'}                         | ${'shouldTestMongoMatrix'}
    ${'spring-data-mongodb.version'}           | ${'shouldTestMongoMatrix'}
    ${'gravitee-common-elasticsearch.version'} | ${'shouldTestSearchMatrix'}
    ${'vertx.version'}                         | ${'shouldTestRedisMatrix'}
  `('a bump of $property in the root pom wakes $woken alone', ({ property, woken }) => {
    Object.entries(matrices).forEach(([predicate, matrix]) => {
      expect([predicate, matrix(['pom.xml'], [property])]).toEqual([predicate, predicate === woken]);
    });
  });

  it('a bump of an unrelated property wakes no matrix', () => {
    Object.values(matrices).forEach((matrix) => expect(matrix(['pom.xml'], ['lucene.version'])).toBe(false));
  });

  describe('strict primary key', () => {
    it('is woken by a changelog', () => {
      expect(shouldTestJdbcStrictPrimaryKey([jdbcChangelog])).toBe(true);
    });

    it('is not woken by JDBC code that leaves the schema alone', () => {
      expect(shouldTestJdbcStrictPrimaryKey([jdbcCode, sharedTest])).toBe(false);
    });

    it('is woken by a change to the matrix itself', () => {
      expect(shouldTestJdbcStrictPrimaryKey([matrixDefinition])).toBe(true);
    });
  });
});

describe('shouldCheckAllFormatting', () => {
  const java = 'gravitee-apim-gateway/gravitee-apim-gateway-core/src/main/java/io/gravitee/gateway/core/Gateway.java';
  const distributionPom = 'gravitee-apim-distribution/pom.xml';

  it('checks everything when nothing is compared, off a pull request', () => {
    expect(shouldCheckAllFormatting([])).toBe(true);
  });

  it.each([java, 'gravitee-apim-gateway/pom.xml'])('checks the changed files alone when %s changed', (file) => {
    expect(shouldCheckAllFormatting([file])).toBe(false);
  });

  it.each([
    '.prettierrc',
    '.prettierignore',
    '.editorconfig',
    'gravitee-apim-repository/gravitee-apim-repository-mongodb/src/main/java/io/gravitee/repository/mongodb/management/upgrade/upgrader/index/.prettierrc',
    '.circleci/scripts/check-changed-files-format.sh',
    '.circleci/ci/src/jobs/backend/job-validate.ts',
    'pom.xml',
    distributionPom,
  ])('checks everything when %s changed', (file) => {
    expect(shouldCheckAllFormatting([java, file])).toBe(true);
  });

  it('checks the changed files alone when the poms only bump other versions', () => {
    expect(
      shouldCheckAllFormatting(['pom.xml'], { changedVersionProperties: ['lucene.version'], changesOnlyVersionProperties: true }),
    ).toBe(false);
    expect(shouldCheckAllFormatting([distributionPom], { bumpedDistributionVersions: ['gravitee-policy-cache.version'] })).toBe(false);
  });

  it('checks everything when a pom bumps prettier', () => {
    expect(
      shouldCheckAllFormatting(['pom.xml'], {
        changedVersionProperties: ['prettier-maven-plugin.version'],
        changesOnlyVersionProperties: true,
      }),
    ).toBe(true);
  });
});
