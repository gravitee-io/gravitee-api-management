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
import { Command, Config, Job, commands, reusable } from '../../circleci-config';
import { config } from '../../config';
import { OpenJdkNodeExecutor } from '../../executors';
import { CircleCIEnvironment } from '../../pipelines';
import { AzureArtifactsTokenCommand, RestoreMavenJobCacheCommand } from '../../commands';
import { keeper } from '../../orbs/keeper';

/**
 * Promotes the release just published to the `public` view of the Azure feed: customers read the
 * feed through that view only, and it holds what used to go to Maven Central.
 *
 * Kept apart from the publish job so that "Rerun from failed" replays the promotion alone: the
 * feed refuses a release it already holds, so a rerun of the publish job could only fail on its
 * deploy. The script skips the modules already in the view, which makes a rerun finish the job.
 */
export class PromoteReleaseJob {
  private static jobName: string = 'job-promote-release';

  /**
   * @param checkoutRef the tag holding the tree that was published, as given to the publish job.
   */
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment, checkoutRef: string = environment.graviteeioVersion): Job {
    dynamicConfig.importOrb(keeper);

    if (environment.isDryRun) {
      return new Job(PromoteReleaseJob.jobName, OpenJdkNodeExecutor.create('small'), [
        new commands.Run({
          name: 'Nothing to promote - Dry Run',
          command: `echo "DRY RUN Mode. ${checkoutRef} was never published, so there is nothing to promote."`,
        }),
      ]);
    }

    const restoreMavenJobCacheCmd = RestoreMavenJobCacheCommand.get(environment);
    dynamicConfig.addReusableCommand(restoreMavenJobCacheCmd);
    const azureArtifactsTokenCmd = AzureArtifactsTokenCommand.get(dynamicConfig);
    dynamicConfig.addReusableCommand(azureArtifactsTokenCmd);

    const steps: Command[] = [
      new commands.Checkout(),
      new commands.Run({
        name: `Checkout tag ${checkoutRef}`,
        command: `git checkout ${checkoutRef}`,
      }),
      // The publish job's cache: the effective POM resolves the same parents and plugins.
      new reusable.ReusedCommand(restoreMavenJobCacheCmd, { jobName: 'job-publish-release' }),
      new commands.workspace.Attach({ at: '.' }),
      new reusable.ReusedCommand(azureArtifactsTokenCmd),
      new reusable.ReusedCommand(keeper.commands['env-export'], {
        'secret-url': config.secrets.githubApiToken,
        'var-name': 'GITHUB_TOKEN',
      }),
      new commands.Run({
        name: 'Promote the release to the @public view of the Azure feed',
        environment: {
          MAVEN_SETTINGS: config.maven.settingsFile,
          MAVEN_PROFILES: 'gio-release',
        },
        command: 'bash .circleci/scripts/promote-to-view.sh',
      }),
      new commands.StoreArtifacts({ path: '/tmp/promote-to-view', destination: 'promote-to-view' }),
    ];

    return new Job(PromoteReleaseJob.jobName, OpenJdkNodeExecutor.create('medium'), steps);
  }
}
