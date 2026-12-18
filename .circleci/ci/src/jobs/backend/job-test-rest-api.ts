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
import { commands, Config } from '../../circleci-config';
import { config } from '../../config';
import { UbuntuExecutor } from '../../executors';
import { AbstractTestJob } from './abstract-job-test';
import { CircleCIEnvironment } from '../../pipelines';
import { mavenParallelism } from '../../utils';

const REST_API = 'gravitee-apim-rest-api';
const EXCLUDED_MODULES = ['.', `${REST_API}/gravitee-apim-rest-api-kafka-explorer`];
const ISOLATED_MODULES: Record<string, string> = {
  service: `${REST_API}/gravitee-apim-rest-api-service`,
  'management-v2-rest': `${REST_API}/gravitee-apim-rest-api-management-v2/gravitee-apim-rest-api-management-v2-rest`,
  'management-rest': `${REST_API}/gravitee-apim-rest-api-management/gravitee-apim-rest-api-management-rest`,
  'portal-rest': `${REST_API}/gravitee-apim-rest-api-portal/gravitee-apim-rest-api-portal-rest`,
};

function restApiTestsCommand(): string {
  const maven = `mvn --fail-fast -s ${config.maven.settingsFile} dependency:properties jacoco:prepare-agent surefire:test --no-transfer-progress -Drest-api-modules -nsu`;
  const others = [...EXCLUDED_MODULES, ...Object.values(ISOLATED_MODULES)].map((module) => `!${module}`).join(',');
  const groups = [
    ...Object.entries(ISOLATED_MODULES).map(([name, module]) => `run ${name} -pl '${module}'`),
    `run others -pl '${others}' ${mavenParallelism('large')}`,
  ];
  return `pids=()
run() {
  local name=$1
  shift
  (set -o pipefail; ${maven} "$@" 2>&1 | awk -v prefix="[$name] " '{ print prefix $0; fflush() }') &
  pids+=($!)
}
${groups.join('\n')}
status=0
for pid in "\${pids[@]}"; do
  wait "$pid" || status=1
done
exit $status`;
}

export class TestRestApiJob extends AbstractTestJob {
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    return super.create(
      dynamicConfig,
      environment,
      'job-test-rest-api',
      [
        new commands.cache.Restore({
          keys: [`${config.cache.prefix}-rest-api-classes-{{ .Environment.CIRCLE_WORKFLOW_WORKSPACE_ID }}`],
        }),
        new commands.Run({
          // The classes `Build backend` compiled, kept out of the shared workspace so that only
          // this job pays for them. Failing here rather than recompiling is deliberate: a silent
          // fallback would hand back the wall clock this job exists to save.
          name: 'Restore the compiled rest-api classes',
          command: `tar -xf ${config.cache.restApiClassesArchive}`,
        }),
        new commands.Run({
          // Goals, not a lifecycle phase. `Build backend` has already compiled these modules and
          // generated their models, and the step above brings the result back: running `test` here
          // would rewrite the generated sources and recompile all of it for nothing.
          //
          // surefire needs two of them first — dependency:properties resolves the mockito agent path
          // and jacoco:prepare-agent fills argLine — or it hands `@{argLine}` to the JVM verbatim.
          //
          // standalone-container depends on two Gamma artifacts this reactor no longer builds, and
          // management-v2-rest on kafka-explorer, which has a job of its own — all three come from the
          // local repository. -nsu keeps a published snapshot from taking the place of the one
          // `Build backend` just installed. Yarn went with Gamma: nothing here needs it.
          //
          // -pl '!.' drops the aggregator from the reactor. It is the one pom with no gravitee-apim-parent
          // above it, so the jacoco prefix does not resolve there and Maven would either fail outright or
          // reach for the latest release instead of the version the build pins.
          //
          // One reactor would start a module's tests only once those of every module it depends on have
          // finished, and nothing here needs them to: the classes are compiled and installed already.
          // The longest modules therefore run in reactors of their own, side by side, and read their
          // dependencies from the local repository.
          name: `Run Rest API tests`,
          command: restApiTestsCommand(),
        }),
        new commands.Run({
          // report-aggregate is bound to the test phase, which no longer runs, so it is invoked here --
          // over the same module selection as the tests, not over the coverage module alone. The mojo
          // keeps only the dependencies it can find among the projects of the current session: narrow
          // the selection to the coverage module and every one of them resolves from the local
          // repository instead, leaving an empty report that Sonar reads as 0% coverage.
          name: `Aggregate coverage`,
          command: `mvn -s ${config.maven.settingsFile} org.jacoco:jacoco-maven-plugin:report-aggregate --no-transfer-progress -Drest-api-modules -pl '!.,!gravitee-apim-rest-api/gravitee-apim-rest-api-kafka-explorer' -nsu`,
        }),
      ],
      UbuntuExecutor.create('large'),
      ['gravitee-apim-rest-api/gravitee-apim-rest-api-coverage/target/site/jacoco-aggregate/'],
    );
  }
}
