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
import { PinCoreJob, PrepareDistributionReleaseJob, PromoteReleaseJob, PublishReleaseJob, SetupJob, UploadReleaseJob } from '../jobs';
import { CircleCIEnvironment } from '../pipelines';
import { config } from '../config';
import { CORE_TAG_FILTER, distributionReleaseVersion, parse } from '../utils';

/**
 * Publishes the core reactor from the tag that started the pipeline.
 *
 * There is no commit, tag or version bump here: `yarn prepare-core-release` has already done all
 * three, and pushing the tag is what started this. The lane only publishes, which is what makes it
 * safe to replay — running it again on the same tag produces the same artefacts.
 */
export class WorkflowCoreRelease {
  private static workflowName = 'core_release';

  /**
   * Every job repeats the tag filter. The continued configuration is a pipeline of its own, so it
   * inherits nothing from the filter that let the setup job run: without this, a pushed tag starts
   * the pipeline and then runs no job at all.
   */
  private static readonly tagOnly = {
    branches: { ignore: ['/.*/'] },
    tags: { only: [CORE_TAG_FILTER] },
  };

  static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    const setupJob = SetupJob.create(dynamicConfig);
    dynamicConfig.addJob(setupJob);

    const publishReleaseJob = PublishReleaseJob.create(dynamicConfig, environment, environment.tag);
    dynamicConfig.addJob(publishReleaseJob);

    const uploadReleaseJob = UploadReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(uploadReleaseJob);

    const promoteReleaseJob = PromoteReleaseJob.create(dynamicConfig, environment, environment.tag);
    dynamicConfig.addJob(promoteReleaseJob);

    const pinCoreJob = PinCoreJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(pinCoreJob);

    const jobs = [
      new workflow.WorkflowJob(setupJob, { context: config.jobContext, name: 'Setup', filters: WorkflowCoreRelease.tagOnly }),

      new workflow.WorkflowJob(publishReleaseJob, {
        context: config.jobContext,
        name: 'Publish release',
        requires: ['Setup'],
        filters: WorkflowCoreRelease.tagOnly,
      }),

      new workflow.WorkflowJob(uploadReleaseJob, {
        context: config.jobContext,
        name: 'Upload the release to the Azure feed',
        requires: ['Publish release'],
        filters: WorkflowCoreRelease.tagOnly,
      }),
      new workflow.WorkflowJob(promoteReleaseJob, {
        context: config.jobContext,
        name: 'Promote the release to the public view',
        requires: ['Upload the release to the Azure feed'],
        filters: WorkflowCoreRelease.tagOnly,
      }),

      // After the upload, never before: the branch assembles the pinned core on its next build, and
      // that core has to exist by then.
      new workflow.WorkflowJob(pinCoreJob, {
        context: config.jobContext,
        name: 'Pin the core',
        requires: ['Upload the release to the Azure feed'],
        filters: WorkflowCoreRelease.tagOnly,
      }),
    ];

    if (environment.releaseDistributionAfter) {
      const { major, minor } = parse(environment.graviteeioVersion).version;
      const prepareDistributionReleaseJob = PrepareDistributionReleaseJob.create(
        dynamicConfig,
        { ...environment, graviteeioVersion: distributionReleaseVersion(environment), branch: `${major}.${minor}.x` },
        { afterCorePin: true },
      );
      dynamicConfig.addJob(prepareDistributionReleaseJob);

      // After the pin, never before: the distribution assembles the core it pins.
      jobs.push(
        new workflow.WorkflowJob(prepareDistributionReleaseJob, {
          context: config.jobContext,
          name: 'Tag the distribution release',
          requires: ['Pin the core'],
          filters: WorkflowCoreRelease.tagOnly,
        }),
      );
    }

    return new Workflow(WorkflowCoreRelease.workflowName, jobs);
  }
}
