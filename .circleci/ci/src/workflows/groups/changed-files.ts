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
import { config } from '../../config';
import type { CircleCIEnvironment } from '../../pipelines';

/**
 * Which parts of the build a set of changed files should wake up.
 *
 * These predicates are the single place where "this change can only affect X" is expressed.
 * They live apart from any one workflow because several of them need the same answers, and
 * because narrowing or widening a predicate is a deliberate change to CI coverage that
 * deserves to be reviewed on its own.
 */
/**
 * The module directory each changed file belongs to: its first path segment, once.
 *
 * Most predicates answer "which module did this touch", so they match on this rather than on the
 * whole path. Matching a substring such as `package.json` or `.gitignore` against full paths would
 * let any nested one wake the whole product. The few rules that need to tell subtrees of a module
 * apart read the full path instead, and say so.
 */
export function changedModules(changedFiles: string[]): string[] {
  return [...new Set(changedFiles.map((file) => file.split('/')[0]))];
}

export function touchesDistribution(changedFiles: string[]): boolean {
  return changedModules(changedFiles).some((file) => file.includes('gravitee-apim-distribution'));
}

export function shouldBuildAll(changedFiles: string[]): boolean {
  const baseDepsIdentifiers = ['.circleci', '.gitignore', '.prettierrc'];
  // The root pom is matched exactly. These identifiers are substrings, so listing 'pom.xml' here
  // meant that touching any pom in the repository — a plugin version bump included — rebuilt and
  // retested the whole product. Module poms are covered by the per-module predicates below.
  return changedModules(changedFiles).some(
    (file) => file === 'pom.xml' || baseDepsIdentifiers.some((identifier) => file.includes(identifier)),
  );
}

/**
 * The parts of the CI project no frontend job is made of.
 *
 * Listing what is left out rather than what counts errs the safe way: a file added anywhere else in
 * .circleci wakes the frontend jobs without anyone remembering to add it here.
 */
const CI_PATHS_WITHOUT_FRONTEND = [
  /^\.circleci\/ci\/src\/jobs\/(backend|helm|test-container)\//,
  /^\.circleci\/ci\/src\/workflows\/workflow-[^/]*release\.ts$/,
  // The generator's own specs and fixtures: the setup job runs them, whatever they describe.
  /^\.circleci\/ci\/src\/(.+\/)?tests\//,
];

function affectsFrontendJobs(file: string): boolean {
  return file.split('/')[0] === '.circleci' && !CI_PATHS_WITHOUT_FRONTEND.some((path) => path.test(file));
}

/**
 * The root pom is left out: the frontend projects are linted, tested and built by yarn, and read
 * nothing Maven produces.
 */
export function shouldBuildAllFront(changedFiles: string[]): boolean {
  // '.yarn' stands for both the patches directory and .yarnrc.yml.
  const frontDepsIdentifiers = [
    'package.json',
    'nx.json',
    'yarn.lock',
    'tsconfig.base.json',
    'eslint-angular-base.js',
    '.yarn',
    '.nvmrc',
    '.gitignore',
    '.prettierrc',
  ];
  return (
    changedModules(changedFiles).some((file) => frontDepsIdentifiers.some((identifier) => file.includes(identifier))) ||
    // Full paths: the exclusions are subtrees of .circleci.
    changedFiles.some(affectsFrontendJobs)
  );
}

export function shouldBuildHelm(changedFiles: string[]): boolean {
  const helmDepsIdentifiers = ['helm'];
  return (
    shouldBuildAll(changedFiles) ||
    changedModules(changedFiles).some((file) => helmDepsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

export function shouldBuildWebuiLibs(changedFiles: string[]): boolean {
  return shouldBuildAllFront(changedFiles) || changedModules(changedFiles).some((file) => file.includes('gravitee-apim-webui-libs'));
}

export function shouldBuildConsole(changedFiles: string[]): boolean {
  return (
    shouldBuildAllFront(changedFiles) ||
    changedModules(changedFiles).some((file) => file.includes(config.components.console.workdir)) ||
    changedModules(changedFiles).some((file) => file.includes('gravitee-apim-webui-libs'))
  );
}

export function shouldBuildPortalNext(changedFiles: string[]): boolean {
  return (
    shouldBuildAllFront(changedFiles) ||
    changedModules(changedFiles).some((file) => file.includes(config.components.portal.next.project)) ||
    changedModules(changedFiles).some((file) => file.includes('gravitee-apim-webui-libs'))
  );
}

export function shouldBuildPortal(changedFiles: string[]): boolean {
  return (
    shouldBuildAllFront(changedFiles) ||
    changedModules(changedFiles).some(
      (file) => file.includes(config.components.portal.workdir) && !file.includes(config.components.portal.next.project),
    )
  );
}

/**
 * Drives the Gamma frontend jobs, the tests of the modules' UI included, and whether `Build backend` builds the UI of the Gamma modules.
 *
 * Any .circleci file counts, unlike for the other frontends: `Build backend` is what builds that UI.
 * The web libs do too, as a Gamma module embeds gravitee-markdown.
 */
export function shouldBuildGammaUI(changedFiles: string[]): boolean {
  return (
    shouldBuildAllFront(changedFiles) ||
    changedModules(changedFiles).some((file) =>
      ['.circleci', 'gravitee-apim-webui-libs', config.components.gamma.rootDir].some((identifier) => file.includes(identifier)),
    )
  );
}

/** The distribution pins the Gamma modules released from other repositories, each with its own graphene. */
export function shouldCheckGrapheneVersions(changedFiles: string[]): boolean {
  return shouldBuildGammaUI(changedFiles) || touchesDistribution(changedFiles);
}

export function shouldBuildBackend(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = [
    'pom.xml',
    'gravitee-apim-bom',
    'gravitee-apim-common',
    'gravitee-apim-definition',
    'gravitee-apim-distribution',
    'gravitee-apim-gateway',
    'gravitee-apim-distribution/gravitee-apim-distribution-integration-tests',
    'gravitee-apim-parent',
    'gravitee-apim-plugin',
    'gravitee-apim-reporter',
    'gravitee-apim-repository',
    'gravitee-apim-rest-api',
    'gravitee-gamma',
  ];
  return (
    shouldBuildAll(changedFiles) ||
    changedModules(changedFiles).some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

export function shouldTestAllBackend(changedFiles: string[]): boolean {
  // Same reasoning as shouldBuildAll: only the root pom is a trunk-wide change. The modules that
  // genuinely affect everything — the bom, the parent, common, definition, repository — are listed
  // explicitly right below.
  const mavenProjectsIdentifiers = [
    'gravitee-apim-bom',
    'gravitee-apim-common',
    'gravitee-apim-definition',
    'gravitee-apim-parent',
    'gravitee-apim-repository',
  ];
  // No need to test the root pom here: shouldBuildAll, called just above, already does.
  return (
    shouldBuildAll(changedFiles) ||
    changedModules(changedFiles).some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

export function shouldTestDefinition(changedFiles: string[]): boolean {
  return shouldTestAllBackend(changedFiles) || changedModules(changedFiles).some((file) => file.includes('gravitee-apim-definition'));
}

export function shouldTestIntegrationTests(changedFiles: string[]): boolean {
  // The suites assemble the distribution with its real plugins, so the distribution — the plugin
  // version catalog included — is what they answer to. A bundled plugin bump is exactly the case
  // they exist to verify.
  //
  // Engine changes no longer trigger them. They are the slowest suites in the pipeline and they
  // exercise an assembly the engine pull request is not changing; the scheduled build runs them
  // every night against the branch, and anyone who wants them on their own branch triggers the
  // integration_tests pipeline.
  return touchesDistribution(changedFiles);
}

/**
 * The modules of other trees the tests of each suite depend on, directly or not.
 *
 * module-dependencies.spec.ts reads the poms and fails when one is missing here. The setup job runs it
 * whenever a pom changes, so the pull request that adds the dependency is the one that adds the line.
 * It covers Maven dependencies only, not the files a test reads by path: the notification tests of the
 * rest-api read the templates of the distribution, and a change to those alone does not run them.
 */
const GATEWAY_TESTS_DEPENDENCIES = [
  'gravitee-apim-plugin/gravitee-apim-plugin-apiservice/gravitee-apim-plugin-apiservice-handler/',
  'gravitee-apim-plugin/gravitee-apim-plugin-endpoint/gravitee-apim-plugin-endpoint-handler/',
  'gravitee-apim-plugin/gravitee-apim-plugin-endpoint/gravitee-apim-plugin-endpoint-http-proxy/',
  'gravitee-apim-plugin/gravitee-apim-plugin-endpoint/gravitee-apim-plugin-endpoint-mock/',
  'gravitee-apim-plugin/gravitee-apim-plugin-entrypoint/gravitee-apim-plugin-entrypoint-handler/',
  'gravitee-apim-plugin/gravitee-apim-plugin-reactor/gravitee-apim-plugin-reactor-handler/',
  'gravitee-apim-plugin/gravitee-apim-plugin-secrets/',
  'gravitee-apim-reporter/gravitee-apim-reporter-common/',
  'gravitee-gamma/gravitee-gamma-definition-model/',
];
const PLUGIN_TESTS_DEPENDENCIES = [
  'gravitee-apim-gateway/gravitee-apim-gateway-services/gravitee-apim-gateway-services-sync/',
  'gravitee-apim-reporter/gravitee-apim-reporter-common/',
  'gravitee-apim-rest-api/gravitee-apim-rest-api-common/',
  'gravitee-gamma/gravitee-gamma-definition-model/',
];
const REST_API_TESTS_DEPENDENCIES = [
  'gravitee-apim-plugin/gravitee-apim-plugin-apiservice/gravitee-apim-plugin-apiservice-handler/',
  'gravitee-apim-plugin/gravitee-apim-plugin-endpoint/gravitee-apim-plugin-endpoint-handler/',
  'gravitee-apim-plugin/gravitee-apim-plugin-entrypoint/gravitee-apim-plugin-entrypoint-handler/',
  'gravitee-gamma/gravitee-gamma-definition-model/',
  'gravitee-gamma/gravitee-gamma-plugin/gravitee-gamma-plugin-module/',
  'gravitee-gamma/gravitee-gamma-rest-api/',
];

export function shouldTestGateway(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-repository', 'gravitee-apim-gateway'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedModules(changedFiles).some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier))) ||
    touchesAnyOf(changedFiles, GATEWAY_TESTS_DEPENDENCIES)
  );
}

export function shouldTestGatewayIntegration(changedFiles: string[]): boolean {
  // The suites run the engine against the plugins of this repository, so a change to either is in scope.
  return shouldTestGateway(changedFiles) || changedModules(changedFiles).some((file) => file.includes('gravitee-apim-plugin'));
}

export function shouldTestReporter(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-reporter'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedModules(changedFiles).some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

export type RootPomChange = { changedVersionProperties?: string[]; changesOnlyVersionProperties?: boolean };

/**
 * The root pom versions of what no repository module resolves, at any scope, directly or not, each
 * with the Maven group it governs.
 *
 * A property missing from here runs the tests, so a new one is safe by default. `Test repository`
 * fails when a repository module resolves one of these groups: the change that brings such a
 * dependency runs that job, so the list cannot go stale unnoticed. Remove the property then.
 */
export const VERSIONS_WITHOUT_REPOSITORY_TESTS: Record<string, string> = {
  'gravitee-agent-provider-api.version': 'io.gravitee.agentprovider',
  'gravitee-alert-api.version': 'io.gravitee.alert',
  'gravitee-cloud-initializer.version': 'com.graviteesource.cloud',
  'gravitee-cockpit-api.version': 'io.gravitee.cockpit',
  'gravitee-common-mcp.version': 'com.graviteesource.common',
  'gravitee-connector-http.version': 'io.gravitee.connector',
  'gravitee-exchange.version': 'io.gravitee.exchange',
  'gravitee-fetcher-api.version': 'io.gravitee.fetcher',
  'gravitee-integration-api.version': 'io.gravitee.integration',
  'gravitee-json-validation.version': 'io.gravitee.json',
  'gravitee-notifier-api.version': 'io.gravitee.notifier',
  'gravitee-resource-ai-model-api.version': 'io.gravitee.resource',
  'gravitee-resource-api.version': 'io.gravitee.resource',
  'gravitee-resource-auth-provider-api.version': 'io.gravitee.resource',
  'gravitee-resource-cache-provider-api.version': 'io.gravitee.resource',
  'gravitee-resource-content-provider-api.version': 'io.gravitee.resource',
  'gravitee-resource-oauth2-provider-api.version': 'io.gravitee.resource',
  'gravitee-resource-schema-registry-provider-api.version': 'io.gravitee.resource',
  'gravitee-resource-storage-api.version': 'io.gravitee.resource',
  'gravitee-runtime-overlay-definition.version': 'io.gravitee.runtime.overlay',
  'gravitee-scoring-api.version': 'io.gravitee.scoring',
  'gravitee-spec-gen-api.version': 'io.gravitee.spec.gen.api',
  'kafka.version': 'org.apache.kafka',
};

function leavesRepositoryAlone({ changedVersionProperties = [], changesOnlyVersionProperties = false }: RootPomChange): boolean {
  return changesOnlyVersionProperties && changedVersionProperties.every((property) => property in VERSIONS_WITHOUT_REPOSITORY_TESTS);
}

export function shouldTestRepository(allChangedFiles: string[], rootPom: RootPomChange = {}): boolean {
  const changedFiles = leavesRepositoryAlone(rootPom) ? allChangedFiles.filter((file) => file !== 'pom.xml') : allChangedFiles;
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-repository'];
  // These are subtrees of gravitee-apim-reporter, so they are matched on the full path.
  // gravitee-apim-repository-elasticsearch takes these two at test scope: it seeds its fixtures
  // through the reporter's index templates. A reporter-only change can therefore turn this suite
  // red while waking only `Test reporters` — which is how the v4-metrics templates were changed
  // without anything verifying the queries that read them.
  const testScopeDependencies = [
    'gravitee-apim-reporter/gravitee-apim-reporter-common/',
    'gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/',
  ];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedModules(changedFiles).some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier))) ||
    changedFiles.some((file) => testScopeDependencies.some((identifier) => file.startsWith(identifier)))
  );
}

/**
 * The gateway subtree the plugin test suite cannot be affected by.
 *
 * The plugin modules take gravitee-apim-gateway-core and gravitee-apim-gateway-tests-sdk at test
 * scope, and those two reach 24 of the 36 gateway modules transitively — so most of the tree can
 * turn `Test plugins` red. gravitee-apim-gateway-services is the one subtree they do not reach, sync
 * aside, which the tests SDK takes and PLUGIN_TESTS_DEPENDENCIES names: healthcheck, heartbeat, debug
 * and endpoint-discovery are loaded by the gateway at runtime, never by a plugin test.
 *
 * Excluding a subtree rather than listing the 24 modules errs the safe way: a gateway module added
 * anywhere else wakes the suite without anyone remembering to add it here.
 */
const GATEWAY_SUBTREE_WITHOUT_PLUGIN_TESTS = 'gravitee-apim-gateway/gravitee-apim-gateway-services/';

function affectsPluginTests(file: string): boolean {
  return file.split('/')[0].includes('gravitee-apim-gateway') && !file.startsWith(GATEWAY_SUBTREE_WITHOUT_PLUGIN_TESTS);
}

export function shouldTestPlugin(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-plugin'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedModules(changedFiles).some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier))) ||
    // Full paths: the exclusion is a subtree of gravitee-apim-gateway.
    changedFiles.some(affectsPluginTests) ||
    touchesAnyOf(changedFiles, PLUGIN_TESTS_DEPENDENCIES)
  );
}

// The Java side of Gamma. It builds against the rest-api modules, so anything that wakes up the rest-api tests wakes up
// these too. The narrowing works the other way round: a change confined to gravitee-gamma no longer
// drags in the rest-api suites, and — until this predicate existed — ran no test at all.
export function shouldTestGamma(changedFiles: string[]): boolean {
  return shouldTestRestApi(changedFiles) || changedModules(changedFiles).some((file) => file.includes('gravitee-gamma'));
}

export function shouldTestRestApi(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-repository', 'gravitee-apim-rest-api'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedModules(changedFiles).some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier))) ||
    touchesAnyOf(changedFiles, REST_API_TESTS_DEPENDENCIES)
  );
}

/**
 * Whether a change can only affect the distribution, and should therefore be assembled against the
 * core it pins rather than the one this branch is developing.
 *
 * The pull request that advances the pin is the case this exists for: built against the branch's
 * core it would exercise something other than what merging it ships, and go green having proved
 * nothing. An empty list means the changed files are unknown — a master or support-branch build —
 * and those keep assembling the branch's own core.
 *
 * It is deliberately no narrower than the whole distribution: a test-only change is in scope, and on
 * a support branch it runs against the pinned core rather than the branch's — which is what the
 * distribution will ship, so it is the more honest of the two answers anyway.
 */
export function assemblesPinnedCore(changedFiles: string[]): boolean {
  const distribution = 'gravitee-apim-distribution';
  // Anchored rather than `includes`, unlike the predicates above: a false positive here assembles a
  // core the change is not about, so a sibling directory whose name merely starts the same way must
  // not match.
  return changedFiles.length > 0 && changedFiles.every((file) => file === distribution || file.startsWith(`${distribution}/`));
}

// Pinned next to the plugins, and every suite answers to them: the connector is reached through the tests SDK, the
// release manifest plugin assembles the distributions.
const VERSIONS_NEEDING_THE_WHOLE_SUITE = ['gravitee-connector-http.version', 'gravitee-apim-release-manifest-maven-plugin.version'];

/**
 * The bundled plugin versions a pull request bumps, when that is all it does: `Integration tests` then
 * runs only the suites that use one of these plugins. Empty means the whole suite.
 *
 * The core is left out by its name, which does not start with `gravitee-`. What else is not a plugin is
 * caught by select-integration-tests.py, which reads the poms, but the whole suite then runs on one machine.
 */
export function bumpedPluginVersions({
  action,
  changedFiles,
  bumpedDistributionVersions = [],
}: Pick<CircleCIEnvironment, 'action' | 'changedFiles' | 'bumpedDistributionVersions'>): string[] {
  const changesOnlyTheCatalog = changedFiles.length === 1 && changedFiles[0] === 'gravitee-apim-distribution/pom.xml';
  // Asked for by hand, the integration_tests pipeline is always the whole suite.
  return action === 'pull_requests' &&
    changesOnlyTheCatalog &&
    bumpedDistributionVersions.every((property) => property.startsWith('gravitee-') && !VERSIONS_NEEDING_THE_WHOLE_SUITE.includes(property))
    ? bumpedDistributionVersions
    : [];
}

const REPOSITORY_MODULES = 'gravitee-apim-repository/gravitee-apim-repository-';

// The shared contract and test suite every engine runs, and the repository parent pom.
const SHARED_REPOSITORY_PATHS = [`${REPOSITORY_MODULES}api/`, `${REPOSITORY_MODULES}test/`, 'gravitee-apim-repository/pom.xml'];

const REPOSITORY_MATRIX_DEFINITION_PATHS = [
  '.circleci/ci/src/workflows/groups/repository-matrices.ts',
  '.circleci/ci/src/jobs/test-container/',
];

function touchesAnyOf(changedFiles: string[], paths: string[]): boolean {
  return changedFiles.some((file) => paths.some((path) => file.startsWith(path)));
}

function touchesRepositoryMatrix(changedFiles: string[], enginePaths: string[]): boolean {
  return touchesAnyOf(changedFiles, [...SHARED_REPOSITORY_PATHS, ...REPOSITORY_MATRIX_DEFINITION_PATHS, ...enginePaths]);
}

// The root pom pins the drivers, so a bump there changes what the engine's tests run against.
function bumpsAnyOf(changedVersionProperties: string[], driverProperties: string[]): boolean {
  return changedVersionProperties.some((property) => driverProperties.includes(property));
}

export function shouldTestJdbcMatrix(changedFiles: string[], changedVersionProperties: string[] = []): boolean {
  return (
    touchesRepositoryMatrix(changedFiles, [`${REPOSITORY_MODULES}jdbc/`]) ||
    bumpsAnyOf(changedVersionProperties, ['postgresql.version', 'mariadb-java-client.version', 'mssql-jdbc.version'])
  );
}

// The strict primary key cell only exercises the changelog migrations.
export function shouldTestJdbcStrictPrimaryKey(changedFiles: string[]): boolean {
  return touchesAnyOf(changedFiles, [...REPOSITORY_MATRIX_DEFINITION_PATHS, `${REPOSITORY_MODULES}jdbc/src/main/resources/liquibase/`]);
}

export function shouldTestMongoMatrix(changedFiles: string[], changedVersionProperties: string[] = []): boolean {
  return (
    touchesRepositoryMatrix(changedFiles, [`${REPOSITORY_MODULES}mongodb/`]) ||
    bumpsAnyOf(changedVersionProperties, ['mongo.version', 'spring-data-mongodb.version'])
  );
}

export function shouldTestSearchMatrix(changedFiles: string[], changedVersionProperties: string[] = []): boolean {
  // The reporter modules seed the analytics fixtures through their index templates.
  return (
    touchesRepositoryMatrix(changedFiles, [
      `${REPOSITORY_MODULES}elasticsearch/`,
      'gravitee-apim-reporter/gravitee-apim-reporter-common/',
      'gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/',
    ]) || bumpsAnyOf(changedVersionProperties, ['gravitee-common-elasticsearch.version'])
  );
}

export function shouldTestRedisMatrix(changedFiles: string[], changedVersionProperties: string[] = []): boolean {
  // The Redis client is vertx-redis-client, versioned with Vert.x.
  return touchesRepositoryMatrix(changedFiles, [`${REPOSITORY_MODULES}redis/`]) || bumpsAnyOf(changedVersionProperties, ['vertx.version']);
}

const FORMAT_SETTINGS = /(^|\/)(\.prettierrc|\.prettierignore|\.editorconfig)$/;

// What runs the check itself: a change there has to be exercised on the whole code base.
const FORMAT_CHECK_PATHS = ['.circleci/scripts/check-changed-files-format.sh', '.circleci/ci/src/jobs/backend/job-validate.ts'];

type PomChanges = Pick<CircleCIEnvironment, 'changedVersionProperties' | 'changesOnlyVersionProperties' | 'bumpedDistributionVersions'>;

/**
 * Whether the formatting of every Java file has to be checked, rather than of the changed ones.
 *
 * Off a pull request nothing is compared, so the list is empty and everything is checked. The two
 * poms that configure prettier count too, unless all they change is the version of something else.
 */
export function shouldCheckAllFormatting(changedFiles: string[], poms: PomChanges = {}): boolean {
  const { changedVersionProperties = [], changesOnlyVersionProperties = false, bumpedDistributionVersions = [] } = poms;
  return (
    changedFiles.length === 0 ||
    changedFiles.some((file) => FORMAT_SETTINGS.test(file)) ||
    touchesAnyOf(changedFiles, FORMAT_CHECK_PATHS) ||
    (changedFiles.includes('pom.xml') && !changesOnlyVersionProperties) ||
    (changedFiles.includes('gravitee-apim-distribution/pom.xml') && bumpedDistributionVersions.length === 0) ||
    [...changedVersionProperties, ...bumpedDistributionVersions].some((property) => property.startsWith('prettier'))
  );
}
