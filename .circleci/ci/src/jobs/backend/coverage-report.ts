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

const JACOCO_CLI_DIR = '/tmp/jacoco-cli';

/** Where a test job leaves the coverage report of a zone, relative to the repository root. */
export function coverageReportPath(zone: string, name = 'coverage'): string {
  return `${zone}/target/jacoco/${name}.xml`;
}

/**
 * The coverage of a zone's tests, as one XML report its Sonar analysis reads.
 *
 * Every data file the tests left against the classes of every module of the zone, so that no
 * module can be left out of the report by forgetting to list it somewhere. The CLI comes from the
 * Maven repository, in the version the build pins for the agent that wrote the data.
 *
 * @param zone the zone directory, e.g. `gravitee-apim-gateway`
 * @param report where to write the report, from {@link coverageReportPath}
 * @param excludedModules module directories whose classes stay out of the report
 */
export function coverageReport(zone: string, report: string, excludedModules: string[] = []): Command[] {
  const pruned = ['*/node_modules', '*/src', ...excludedModules].map((path) => `-path '${path}'`).join(' -o ');
  return [
    new commands.Run({
      name: 'Fetch the JaCoCo CLI',
      command: `JACOCO_VERSION=$(sed -n 's:.*<jacoco-maven-plugin.version>\\(.*\\)</jacoco-maven-plugin.version>.*:\\1:p' pom.xml)
test -n "$JACOCO_VERSION"
mvn -s ${config.maven.settingsFile} dependency:copy -Dartifact=org.jacoco:org.jacoco.cli:"$JACOCO_VERSION":jar:nodeps -DoutputDirectory=${JACOCO_CLI_DIR} -Dmdep.stripVersion=true --no-transfer-progress -N -nsu`,
    }),
    new commands.Run({
      name: 'Report the coverage',
      command: `mkdir -p $(dirname ${report})
java -jar ${JACOCO_CLI_DIR}/org.jacoco.cli-nodeps.jar report $(find ${zone} -path '*/target/jacoco.exec') \\
  $(find ${zone} \\( ${pruned} \\) -prune -o -path '*/target/classes' -type d -print -prune | sed 's/^/--classfiles /') \\
  --xml ${report}`,
    }),
  ];
}
