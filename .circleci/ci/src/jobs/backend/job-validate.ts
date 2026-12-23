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
import { OpenJdkExecutor } from '../../executors';
import { AzureArtifactsTokenCommand, NotifyOnFailureCommand, RestoreMavenJobCacheCommand, SaveMavenJobCacheCommand } from '../../commands';
import { config } from '../../config';
import { CircleCIEnvironment } from '../../pipelines';
import { mavenParallelism } from '../../utils';

export class ValidateJob {
  private static jobName = 'job-validate';
  /**
   * @param checkAllFormatting whether prettier reads every Java file, which is most of what this job
   * costs, or only the ones the branch changes. The license headers are always checked everywhere.
   */
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment, checkAllFormatting: boolean): Job {
    const restoreMavenJobCacheCmd = RestoreMavenJobCacheCommand.get(environment);
    const saveMavenJobCacheCmd = SaveMavenJobCacheCommand.get();
    const notifyOnFailureCmd = NotifyOnFailureCommand.get(dynamicConfig, environment);
    const azureArtifactsTokenCmd = AzureArtifactsTokenCommand.get(dynamicConfig);
    dynamicConfig.addReusableCommand(restoreMavenJobCacheCmd);
    dynamicConfig.addReusableCommand(saveMavenJobCacheCmd);
    dynamicConfig.addReusableCommand(notifyOnFailureCmd);
    dynamicConfig.addReusableCommand(azureArtifactsTokenCmd);

    // A git ref can hold characters the shell would interpret, quotes included.
    const baseRef = `'${environment.baseBranch.replace(/'/g, `'\\''`)}'`;
    const skipPrettier = checkAllFormatting ? '' : ' -Dskip.prettier=true';

    const steps: Command[] = [
      new commands.Checkout(),
      new commands.workspace.Attach({ at: '.' }),
      new reusable.ReusedCommand(restoreMavenJobCacheCmd, { jobName: ValidateJob.jobName }),
      new reusable.ReusedCommand(azureArtifactsTokenCmd),
      new commands.Run({
        name: 'Validate project',
        command: `mvn -s ${config.maven.settingsFile} validate -Dgravitee.archrules.skip=true${skipPrettier} --no-transfer-progress -Pall-modules ${mavenParallelism('large')}`,
      }),
      new commands.Run({
        // Its own reactor, so validated separately. The core version is left at whatever the pom
        // pins — license and prettier do not care which core it names, and this step runs before
        // anything is installed, so the coordinate has to be one somebody publishes.
        //
        // On master that is the branch's own snapshot, republished on every merge. Elsewhere it is a
        // release. What this depends on is that the pin never names a version nobody produces any
        // more: a branch whose code freeze left the pin behind would make every pull request here
        // rest on the snapshot repository not purging it. BX-383 is what closes that.
        name: 'Validate distribution',
        command: `mvn -s ${config.maven.settingsFile} -f gravitee-apim-distribution/pom.xml validate -nsu -Dgravitee.archrules.skip=true${skipPrettier} --no-transfer-progress -Pintegration-tests-modules ${mavenParallelism('large')}`,
      }),
      ...(checkAllFormatting
        ? []
        : [
            new commands.Run({
              name: 'Check the format of the changed files',
              command: `bash .circleci/scripts/check-changed-files-format.sh ${baseRef} -s ${config.maven.settingsFile}`,
            }),
          ]),
      new reusable.ReusedCommand(notifyOnFailureCmd),
      new reusable.ReusedCommand(saveMavenJobCacheCmd, { jobName: ValidateJob.jobName }),
    ];
    return new Job(ValidateJob.jobName, OpenJdkExecutor.create('large'), steps);
  }
}
