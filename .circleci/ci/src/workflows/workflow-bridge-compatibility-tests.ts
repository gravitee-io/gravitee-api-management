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
import { Config, workflow, Workflow } from '../circleci-config';
import { BuildBackendJob, SetupJob } from '../jobs';
import { E2EGenerateSDKJob, E2ELintBuildJob, E2ETestJob } from '../jobs/e2e';
import { config } from '../config';
import { CircleCIEnvironment } from '../pipelines';
import { ValidateJob } from '../jobs/backend';
import { bridgeClientShipsGamma, bridgeClientTags, computeApimVersion } from '../utils';

export class BridgeCompatibilityTestsWorkflow {
  /** The name another job requires to wait for the whole matrix. */
  static readonly matrixAlias = 'bridge-e2e';

  static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    return new Workflow('bridge_compatibility_tests', BridgeCompatibilityTestsWorkflow.jobs(dynamicConfig, environment));
  }

  static jobs(dynamicConfig: Config, environment: CircleCIEnvironment): workflow.WorkflowJob[] {
    const setupJob = SetupJob.create(dynamicConfig);
    dynamicConfig.addJob(setupJob);

    const validateJob = ValidateJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(validateJob);

    const buildBackendJob = BuildBackendJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(buildBackendJob);

    const e2eGenerateSdkJob = E2EGenerateSDKJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(e2eGenerateSdkJob);

    const e2eLintBuildJob = E2ELintBuildJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(e2eLintBuildJob);

    const e2eTestJob = E2ETestJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(e2eTestJob);

    const executionModes = ['v3', 'v4-emulation-engine'];
    const database = 'bridge';
    const clientTags = bridgeClientTags(computeApimVersion(environment), environment.supportBranches, environment.releasedTags);
    // Enabling Gamma on a client that has no Gamma synchronizers would only repeat the disabled run.
    const gammaExclusions = clientTags
      .filter((tag) => !bridgeClientShipsGamma(tag))
      .flatMap((tag) => executionModes.map((mode) => ({ execution_mode: mode, database, gamma: 'enabled', apim_client_tag: tag })));

    const jobs = [
      new workflow.WorkflowJob(setupJob, { context: config.jobContext, name: 'Setup' }),
      new workflow.WorkflowJob(validateJob, { context: config.jobContext, name: 'Validate', requires: ['Setup'] }),
      new workflow.WorkflowJob(buildBackendJob, { context: config.jobContext, name: 'Build backend', requires: ['Validate'] }),
      new workflow.WorkflowJob(e2eGenerateSdkJob, {
        context: config.jobContext,
        name: 'Generate e2e tests SDK',
        requires: ['Build backend'],
      }),
      new workflow.WorkflowJob(e2eLintBuildJob, {
        context: config.jobContext,
        name: 'Lint & Build APIM e2e',
        requires: ['Generate e2e tests SDK'],
      }),
      new workflow.WorkflowJob(e2eTestJob, {
        context: config.jobContext,
        name: 'E2E - << matrix.execution_mode >> - << matrix.apim_client_tag >> - gamma << matrix.gamma >>',
        requires: ['Lint & Build APIM e2e'],
        matrix: {
          execution_mode: executionModes,
          database: [database],
          // A 4.13 gateway only requests some event types when Gamma is enabled.
          gamma: ['disabled', 'enabled'],
          apim_client_tag: clientTags,
        },
        matrixExclude: gammaExclusions,
        matrixAlias: BridgeCompatibilityTestsWorkflow.matrixAlias,
      }),
    ];

    return jobs;
  }
}
