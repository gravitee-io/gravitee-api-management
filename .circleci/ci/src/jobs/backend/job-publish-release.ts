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
import { config } from '../../config';
import { OpenJdkNodeExecutor } from '../../executors';
import { Command } from '@circleci/circleci-config-sdk/dist/src/lib/Components/Commands/exports/Command';
import { CircleCIEnvironment } from '../../pipelines';
import {
  AzureArtifactsTokenCommand,
  InstallYarnCommand,
  PrepareGpgCmd,
  RestoreMavenJobCacheCommand,
  SaveMavenJobCacheCommand,
} from '../../commands';
import { STAGING_DEPLOY_ARGS, persistReleaseStaging } from './job-upload-release';

export class PublishReleaseJob {
  private static jobName: string = 'job-publish-release';
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment): Job {
    const restoreMavenJobCacheCmd = RestoreMavenJobCacheCommand.get(environment);
    const azureArtifactsTokenCmd = AzureArtifactsTokenCommand.get(dynamicConfig);
    dynamicConfig.addReusableCommand(restoreMavenJobCacheCmd);

    const prepareGpgCmd = PrepareGpgCmd.get(dynamicConfig);
    dynamicConfig.addReusableCommand(prepareGpgCmd);

    const saveMavenCacheCmd = SaveMavenJobCacheCommand.get();
    dynamicConfig.addReusableCommand(saveMavenCacheCmd);
    dynamicConfig.addReusableCommand(azureArtifactsTokenCmd);

    // The deploy builds the Gamma UI, whose `yarn install` would otherwise run with the image's
    // yarn 1: it ignores the berry lockfile and lets swagger-ui's React 18 into the shared React.
    const installYarnCmd = InstallYarnCommand.get();
    dynamicConfig.addReusableCommand(installYarnCmd);

    const steps: Command[] = [
      new commands.Checkout(),
      new commands.Run({
        name: `Checkout tag ${environment.graviteeioVersion}`,
        command: `git checkout ${environment.graviteeioVersion}`,
      }),
      new reusable.ReusedCommand(restoreMavenJobCacheCmd, { jobName: PublishReleaseJob.jobName }),
      new reusable.ReusedCommand(installYarnCmd),
      new commands.workspace.Attach({ at: '.' }),
      new reusable.ReusedCommand(prepareGpgCmd),
      new reusable.ReusedCommand(azureArtifactsTokenCmd),
      new commands.Run({
        name: 'Maven deploy to a local staging directory',
        // Not to the feed: the upload job sends the staged files, and can be rerun.
        // `gio-release`, not `gravitee-release`: the latter takes the deploy phase away from
        // maven-deploy-plugin, and altDeploymentRepository would then be a parameter of a
        // plugin that never runs. Same enforcer, GPG signing, sources and javadoc.
        command: `mvn clean deploy --activate-profiles gio-release --batch-mode -T 4 -DskipTests -Dskip.validation=true -Dgravitee.archrules.skip=true --settings ${config.maven.settingsFile} --update-snapshots ${STAGING_DEPLOY_ARGS}`,
      }),
      new reusable.ReusedCommand(saveMavenCacheCmd, { jobName: PublishReleaseJob.jobName }),
      persistReleaseStaging(),
    ];

    return new Job(PublishReleaseJob.jobName, OpenJdkNodeExecutor.create('xlarge'), steps);
  }
}
