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
import { Command, commands, Config } from '../../circleci-config';
import { config } from '../../config';
import { UbuntuExecutor } from '../../executors';
import { AbstractTestJob } from './abstract-job-test';
import { CircleCIEnvironment } from '../../pipelines';
import { mavenParallelism } from '../../utils';

const REST_API = 'gravitee-apim-rest-api';
const SERVICE = `${REST_API}/gravitee-apim-rest-api-service`;
const MANAGEMENT_V2_REST = `${REST_API}/gravitee-apim-rest-api-management-v2/gravitee-apim-rest-api-management-v2-rest`;
const MANAGEMENT_REST = `${REST_API}/gravitee-apim-rest-api-management/gravitee-apim-rest-api-management-rest`;
const KAFKA_EXPLORER = `${REST_API}/gravitee-apim-rest-api-kafka-explorer`;

/**
 * The rest-api modules, in three jobs that each get a machine of their own.
 *
 * One reactor starts a module's tests only once those of every module it depends on have finished,
 * and several reactors side by side on one machine slow each other down as much as they save: the
 * longest modules run in jobs of their own instead.
 *
 * -pl '!.' drops the aggregator from the reactor. It is the one pom with no gravitee-apim-parent
 * above it, so the jacoco prefix does not resolve there and Maven would either fail outright or
 * reach for the latest release instead of the version the build pins. kafka-explorer has a job of
 * its own.
 */
export const REST_API_TEST_GROUPS = {
  service: [SERVICE],
  management: [MANAGEMENT_V2_REST, MANAGEMENT_REST],
  others: ['!.', `!${KAFKA_EXPLORER}`, `!${SERVICE}`, `!${MANAGEMENT_V2_REST}`, `!${MANAGEMENT_REST}`],
};
export type RestApiTestGroup = keyof typeof REST_API_TEST_GROUPS;

/** Where a group leaves its coverage report, relative to the repository root. */
export function restApiCoverageReport(group: RestApiTestGroup): string {
  return `${REST_API}/target/jacoco/${group}.xml`;
}

const JACOCO_CLI_DIR = '/tmp/jacoco-cli';

/**
 * A group's coverage, as one XML report the rest-api analysis reads beside the other two.
 *
 * Its data files against the classes of every module, not only its own: the management tests
 * exercise the service classes too. Sonar adds up what the three reports cover.
 *
 * The CLI rather than report-aggregate: no reactor to resolve, a few seconds instead of two
 * minutes. It comes from the Maven repository, in the version the build pins for the agent that
 * wrote the data.
 */
function coverageReport(group: RestApiTestGroup): Command[] {
  return [
    new commands.Run({
      name: 'Fetch the JaCoCo CLI',
      command: `JACOCO_VERSION=$(sed -n 's:.*<jacoco-maven-plugin.version>\\(.*\\)</jacoco-maven-plugin.version>.*:\\1:p' pom.xml)
test -n "$JACOCO_VERSION"
mvn -s ${config.maven.settingsFile} dependency:copy -Dartifact=org.jacoco:org.jacoco.cli:"$JACOCO_VERSION":jar:nodeps -DoutputDirectory=${JACOCO_CLI_DIR} -Dmdep.stripVersion=true --no-transfer-progress -N -nsu`,
    }),
    new commands.Run({
      name: 'Report the coverage',
      command: `mkdir -p $(dirname ${restApiCoverageReport(group)})
java -jar ${JACOCO_CLI_DIR}/org.jacoco.cli-nodeps.jar report $(find ${REST_API} -path '*/target/jacoco.exec') \\
  $(find ${REST_API} -maxdepth 4 -path '*/target/classes' -type d -not -path '${KAFKA_EXPLORER}/*' | sed 's/^/--classfiles /') \\
  --xml ${restApiCoverageReport(group)}`,
    }),
  ];
}

const restoreCompiledClasses = [
  new commands.cache.Restore({
    keys: [`${config.cache.prefix}-rest-api-classes-{{ .Environment.CIRCLE_WORKFLOW_WORKSPACE_ID }}`],
  }),
  new commands.Run({
    // The classes `Build backend` compiled, kept out of the shared workspace so that only the
    // rest-api jobs pay for them. Failing here rather than recompiling is deliberate: a silent
    // fallback would hand back the wall clock these jobs exist to save.
    name: 'Restore the compiled rest-api classes',
    command: `tar -xf ${config.cache.restApiClassesArchive}`,
  }),
];

export class TestRestApiJob extends AbstractTestJob {
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment, group: RestApiTestGroup) {
    return super.create(
      dynamicConfig,
      environment,
      `job-test-rest-api-${group}`,
      [
        ...restoreCompiledClasses,
        new commands.Run({
          // Goals, not a lifecycle phase. `Build backend` has already compiled these modules and
          // generated their models, and the step above brings the result back: running `test` here
          // would rewrite the generated sources and recompile all of it for nothing.
          //
          // surefire needs two of them first — dependency:properties resolves the mockito agent path
          // and jacoco:prepare-agent fills argLine — or it hands `@{argLine}` to the JVM verbatim.
          //
          // The modules this group leaves out, standalone-container's two Gamma artifacts and
          // kafka-explorer all come from the local repository, where `Build backend` installed them.
          // -nsu keeps a published snapshot from taking the place of the one it just installed.
          name: `Run Rest API tests (${group})`,
          command: `mvn --fail-fast -s ${config.maven.settingsFile} dependency:properties jacoco:prepare-agent surefire:test --no-transfer-progress -Drest-api-modules -pl '${REST_API_TEST_GROUPS[group].join(',')}' -nsu ${mavenParallelism('large')}`,
        }),
        ...coverageReport(group),
      ],
      UbuntuExecutor.create('large'),
      [restApiCoverageReport(group)],
    );
  }
}
