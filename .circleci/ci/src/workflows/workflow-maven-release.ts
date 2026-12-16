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
import { Config, Workflow, workflow } from '@circleci/circleci-config-sdk';
import { PromoteReleaseJob, PublishReleaseJob, ReleaseCommitAndPrepareNextVersionJob, SetupJob, UploadReleaseJob } from '../jobs';
import { CircleCIEnvironment } from '../pipelines';
import { config } from '../config';

export class WorkflowMavenRelease {
  private static workflowName = 'maven_release';

  static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    const setupJob = SetupJob.create(dynamicConfig);
    dynamicConfig.addJob(setupJob);

    const releaseCommitAndPrepareNextVersionJob = ReleaseCommitAndPrepareNextVersionJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(releaseCommitAndPrepareNextVersionJob);

    const publishReleaseJob = PublishReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(publishReleaseJob);

    const uploadReleaseJob = UploadReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(uploadReleaseJob);

    const promoteReleaseJob = PromoteReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(promoteReleaseJob);

    return new Workflow(WorkflowMavenRelease.workflowName, [
      // Setup
      new workflow.WorkflowJob(setupJob, { context: config.jobContext, name: 'Setup' }),

      // Tag release and prepare next version
      new workflow.WorkflowJob(releaseCommitAndPrepareNextVersionJob, {
        context: config.jobContext,
        name: 'Commit and prepare next version',
        requires: ['Setup'],
      }),

      // Build and deploy the JARs to the Azure feed
      new workflow.WorkflowJob(publishReleaseJob, {
        context: config.jobContext,
        name: 'Publish release',
        requires: ['Commit and prepare next version'],
      }),

      new workflow.WorkflowJob(uploadReleaseJob, {
        context: config.jobContext,
        name: 'Upload the release to the Azure feed',
        requires: ['Publish release'],
      }),

      new workflow.WorkflowJob(promoteReleaseJob, {
        context: config.jobContext,
        name: 'Promote the release to the public view',
        requires: ['Upload the release to the Azure feed'],
      }),
    ]);
  }
}
