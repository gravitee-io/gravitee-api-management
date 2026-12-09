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
import { Config, workflow, Workflow } from '@circleci/circleci-config-sdk';
import { BuildBackendJob, SetupJob } from '../jobs';
import { REPOSITORY_MATRICES, repositoryTestJobFor } from './repository-matrices';

import { CircleCIEnvironment } from '../pipelines';

export class RepositoriesTestsWorkflow {
  static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    const setupJob = SetupJob.create(dynamicConfig);
    const buildJob = BuildBackendJob.create(dynamicConfig, environment);

    dynamicConfig.addJob(setupJob);
    dynamicConfig.addJob(buildJob);

    const setupJobName = 'Setup';
    const buildJobName = 'Build';

    return new Workflow('repositories-tests', [
      new workflow.WorkflowJob(setupJob, { name: setupJobName, context: ['cicd-orchestrator'] }),
      new workflow.WorkflowJob(buildJob, { name: buildJobName, context: ['cicd-orchestrator'], requires: [setupJobName] }),
      ...REPOSITORY_MATRICES.map(
        ({ engine, name, matrix }) =>
          new workflow.WorkflowJob(repositoryTestJobFor(engine, dynamicConfig, environment), {
            name,
            context: ['cicd-orchestrator'],
            requires: [buildJobName],
            matrix,
          }),
      ),
    ]);
  }
}
