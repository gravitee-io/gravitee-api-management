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
import { OpenJdkExecutor } from '../../executors';
import { AbstractTestJob } from './abstract-job-test';
import { coverageReport, coverageReportPath } from './coverage-report';
import { GATEWAY_INTEGRATION_TESTS_MODULE } from './job-test-gateway-integration';
import { CircleCIEnvironment } from '../../pipelines';
import { mavenParallelism } from '../../utils';

export class TestGatewayJob extends AbstractTestJob {
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    return super.create(
      dynamicConfig,
      environment,
      'job-test-gateway',
      [
        new commands.Run({
          name: `Run gateway tests`,
          command: `mvn --fail-fast -s ${config.maven.settingsFile} test --no-transfer-progress -Dgateway-modules -pl '!${GATEWAY_INTEGRATION_TESTS_MODULE}' -Dskip.validation=true -Dgravitee.archrules.skip=true ${mavenParallelism('large')}`,
        }),
        ...coverageReport('gravitee-apim-gateway', coverageReportPath('gravitee-apim-gateway')),
      ],
      OpenJdkExecutor.create('large'),
      [coverageReportPath('gravitee-apim-gateway')],
    );
  }
}
