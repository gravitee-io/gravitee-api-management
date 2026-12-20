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
import { AbstractTestJob } from './abstract-job-test';
import { coverageReport, coverageReportPath } from './coverage-report';
import { UbuntuExecutor } from '../../executors';
import { CircleCIEnvironment } from '../../pipelines';

export class TestRepositoryJob extends AbstractTestJob {
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    return super.create(
      dynamicConfig,
      environment,
      'job-test-repository',
      [
        new commands.Run({
          name: `Run repository tests`,
          // Need to use `verify` phase to get repo-test's jar build and shared to mongodb and jdbc repos
          command: `mvn --fail-fast -s ${config.maven.settingsFile} verify --no-transfer-progress -Drepository-modules -Dskip.validation=true -Dgravitee.archrules.skip=true -T 2C`,
        }),
        ...coverageReport('gravitee-apim-repository', coverageReportPath('gravitee-apim-repository')),
      ],
      UbuntuExecutor.create('large'),
      [coverageReportPath('gravitee-apim-repository')],
    );
  }
}
