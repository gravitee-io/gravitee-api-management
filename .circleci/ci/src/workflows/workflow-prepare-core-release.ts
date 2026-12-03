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
import { Config, Workflow, workflow } from '../circleci-config';
import { PrepareCoreReleaseJob } from '../jobs';
import { CircleCIEnvironment } from '../pipelines';
import { config } from '../config';
import { BridgeCompatibilityTestsWorkflow } from './workflow-bridge-compatibility-tests';

export class WorkflowPrepareCoreRelease {
  private static workflowName = 'prepare_core_release';

  static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    const prepareCoreReleaseJob = PrepareCoreReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(prepareCoreReleaseJob);

    // A dry run tags nothing, so there is no release to hold back.
    const gateJobs = environment.isDryRun ? [] : BridgeCompatibilityTestsWorkflow.jobs(dynamicConfig, environment);

    return new Workflow(WorkflowPrepareCoreRelease.workflowName, [
      ...gateJobs,
      new workflow.WorkflowJob(prepareCoreReleaseJob, {
        context: config.jobContext,
        name: 'Tag the core release',
        requires: environment.isDryRun ? undefined : [BridgeCompatibilityTestsWorkflow.matrixAlias],
      }),
    ]);
  }
}
