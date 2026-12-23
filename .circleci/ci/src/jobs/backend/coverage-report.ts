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
import { Command, commands } from '../../circleci-config';
import { config } from '../../config';

/** Where a test job leaves the coverage report of a zone, relative to the repository root. */
export function coverageReportPath(zone: string): string {
  return `${zone}/target/jacoco/coverage.xml`;
}

/** Where the JaCoCo CLI sits in the local repository; `Build backend` hands it on through its cache. */
export const JACOCO_CLI_REPOSITORY = '~/.m2/repository/org/jacoco/org.jacoco.cli';

/**
 * Puts the JaCoCo CLI the build pins in the local repository, resolving it only when it is missing,
 * and exports its path as `JACOCO_CLI` to the steps that follow.
 */
export function fetchJacocoCli(): Command {
  return new commands.Run({
    name: 'Fetch the JaCoCo CLI',
    command: `JACOCO_VERSION=$(sed -n 's:.*<jacoco-maven-plugin.version>\\(.*\\)</jacoco-maven-plugin.version>.*:\\1:p' pom.xml)
test -n "$JACOCO_VERSION"
JACOCO_CLI=${JACOCO_CLI_REPOSITORY}/$JACOCO_VERSION/org.jacoco.cli-$JACOCO_VERSION-nodeps.jar
if [ ! -f "$JACOCO_CLI" ]; then
  mvn -s ${config.maven.settingsFile} dependency:get -Dartifact=org.jacoco:org.jacoco.cli:"$JACOCO_VERSION":jar:nodeps -Dtransitive=false --no-transfer-progress -N -nsu
fi
echo "export JACOCO_CLI=$JACOCO_CLI" >> "$BASH_ENV"`,
  });
}

/**
 * The coverage of a zone's tests, as one XML report its Sonar analysis reads.
 *
 * Every data file the tests left against the classes of every module of the zone, so that no
 * module can be left out of the report by forgetting to list it somewhere. The CLI is the one the
 * build pins for the agent that wrote the data, which `Build backend` leaves in the cache every test
 * job restores: Maven only runs here if that cache is missing.
 *
 * Without any data file the CLI would only warn and report 0 %, so the step fails instead.
 *
 * @param zone the zone directory, e.g. `gravitee-apim-gateway`
 * @param excludedModules module directories whose classes stay out of the report
 */
export function coverageReport(zone: string, excludedModules: string[] = []): Command[] {
  const report = coverageReportPath(zone);
  const pruned = ['*/node_modules', '*/src', ...excludedModules].map((path) => `-path '${path}'`).join(' -o ');
  return [
    fetchJacocoCli(),
    new commands.Run({
      name: 'Report the coverage',
      command: `EXECUTION_DATA=$(find ${zone} -path '*/target/jacoco.exec')
if [ -z "$EXECUTION_DATA" ]; then
  echo "No jacoco.exec under ${zone}: the tests ran without the JaCoCo agent." >&2
  exit 1
fi
mkdir -p $(dirname ${report})
java -jar "$JACOCO_CLI" report $EXECUTION_DATA \\
  $(find ${zone} \\( ${pruned} \\) -prune -o -path '*/target/classes' -type d -print -prune | sed 's/^/--classfiles /') \\
  --xml ${report}`,
    }),
  ];
}
