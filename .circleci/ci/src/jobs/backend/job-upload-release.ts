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
import { commands, Config, Job, reusable } from '@circleci/circleci-config-sdk';
import { Command } from '@circleci/circleci-config-sdk/dist/src/lib/Components/Commands/exports/Command';
import { OpenJdkNodeExecutor } from '../../executors';
import { CircleCIEnvironment } from '../../pipelines';
import { azureArtifactsTokenEnvironment } from '../../commands';
import { keeper } from '../../orbs/keeper';

const STAGING_ROOT = '/tmp';
const STAGING_DIRECTORY = 'release-staging';
const RELEASE_STAGING = `${STAGING_ROOT}/${STAGING_DIRECTORY}`;

/** What a publish job passes to `mvn deploy` instead of the feed, for this job to upload. */
export const STAGING_DEPLOY_ARGS = `-DaltDeploymentRepository=release-staging::file://${RELEASE_STAGING}`;

/** The step a publish job ends with, handing the staged release to this job. */
export function persistReleaseStaging(): Command {
  return new commands.workspace.Persist({ root: STAGING_ROOT, paths: [STAGING_DIRECTORY] });
}

/**
 * Uploads to the Azure feed the release a publish job deployed to RELEASE_STAGING.
 *
 * The feed is immutable: a `mvn deploy` failing half way would leave a version that no rerun can
 * complete. This job can be rerun until everything is there: it skips what the feed already holds
 * identical, and fetches a new token as it goes. See .circleci/scripts/upload-to-feed.sh.
 */
export class UploadReleaseJob {
  private static jobName: string = 'job-upload-release';

  public static create(dynamicConfig: Config, environment: CircleCIEnvironment): Job {
    dynamicConfig.importOrb(keeper);

    if (environment.isDryRun) {
      return new Job(UploadReleaseJob.jobName, OpenJdkNodeExecutor.create('small'), [
        new commands.Run({
          name: 'Nothing to upload - Dry Run',
          command: 'echo "DRY RUN Mode. Nothing was staged, so there is nothing to upload."',
        }),
      ]);
    }

    const steps: Command[] = [
      new commands.Checkout(),
      new commands.workspace.Attach({ at: STAGING_ROOT }),
      new reusable.ReusedCommand(keeper.commands['install']),
      new commands.Run({
        name: 'Upload the staged release to the Azure feed',
        environment: { ...azureArtifactsTokenEnvironment(), UPLOAD_STAGING: RELEASE_STAGING },
        command: 'bash .circleci/scripts/upload-to-feed.sh',
      }),
      new commands.StoreArtifacts({ path: '/tmp/feed-upload', destination: 'feed-upload' }),
    ];
    return new Job(UploadReleaseJob.jobName, OpenJdkNodeExecutor.create('medium'), steps);
  }
}
