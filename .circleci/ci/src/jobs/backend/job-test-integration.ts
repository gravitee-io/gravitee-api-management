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
import { UbuntuExecutor } from '../../executors';
import {
  AzureArtifactsTokenCommand,
  NotifyOnFailureCommand,
  RestoreMavenJobCacheCommand,
  SaveMavenJobCacheCommand,
  withJdk,
} from '../../commands';
import { CircleCIEnvironment } from '../../pipelines';
import { computeApimVersion } from '../../utils';
import { assemblesPinnedCore, bumpedPluginVersions } from '../../workflows/groups/changed-files';

const SELECTED_TESTS = '/tmp/selected-tests';

export class TestIntegrationJob {
  private static jobName = 'job-test-integration';

  public static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    const restoreMavenJobCacheCmd = RestoreMavenJobCacheCommand.get(environment);
    const saveMavenJobCacheCmd = SaveMavenJobCacheCommand.get();
    const notifyOnFailureCmd = NotifyOnFailureCommand.get(dynamicConfig, environment);
    const azureArtifactsTokenCmd = AzureArtifactsTokenCommand.get(dynamicConfig);
    dynamicConfig.addReusableCommand(restoreMavenJobCacheCmd);
    dynamicConfig.addReusableCommand(azureArtifactsTokenCmd);
    dynamicConfig.addReusableCommand(saveMavenJobCacheCmd);
    dynamicConfig.addReusableCommand(notifyOnFailureCmd);
    const executor = UbuntuExecutor.create();

    // Same rule as job-build-backend: a distribution-only change is tested against the core it pins.
    const coreVersion = assemblesPinnedCore(environment.changedFiles) ? '' : ` -Dapim.core.version=${computeApimVersion(environment)}`;

    const bumpedPlugins = bumpedPluginVersions(environment);
    const selects = bumpedPlugins.length > 0;

    const steps: Command[] = [
      new commands.Checkout(),
      ...withJdk(dynamicConfig, executor),
      new commands.workspace.Attach({ at: '.' }),
      new reusable.ReusedCommand(restoreMavenJobCacheCmd, { jobName: TestIntegrationJob.jobName }),
      new reusable.ReusedCommand(azureArtifactsTokenCmd),
      new commands.cache.Restore({
        keys: [`${config.cache.prefix}-build-apim-{{ .Environment.CIRCLE_WORKFLOW_WORKSPACE_ID }}`],
      }),
      ...(selects ? [TestIntegrationJob.selectTests(bumpedPlugins, coreVersion)] : []),
      new commands.Run({
        name: 'Run tests',
        command: `cd gravitee-apim-distribution/gravitee-apim-distribution-integration-tests
# List all tests
circleci tests glob "src/test/java/**/*Test.java" | sed -e 's#^src/test/java/\\(.*\\)\\.java#\\1#' | tr "/" "." > all-tests

# List all tests to run on this executor
cat ${selects ? SELECTED_TESTS : 'all-tests'} | circleci tests split --split-by=timings --timings-type=classname --time-default=10s > tests-to-run

# Compute exclusion list (use grep to invert the include list to an exclude list)
cat all-tests | grep -xvf tests-to-run > /tmp/ignore_list${selects ? ' || true' : ''}

# Add * add the end of each line of ignore_list to also exclude all inner classes
sed -i 's/$/*/' /tmp/ignore_list

# Display tests to run on this executor
echo "Following test files will run on this executor:"
cat tests-to-run

# Run tests with rerunFailingTestsCount=3 because some integration tests related to RabbitMQ or Websocket are randomly failing on the CI
mvn --fail-fast -s ../../.gravitee.settings.xml test --no-transfer-progress -nsu${coreVersion} -Dskip.validation=true -Dgravitee.archrules.skip=true -Dsurefire.excludesFile=/tmp/ignore_list -Dsurefire.rerunFailingTestsCount=3 -Dsurefire.exitTimeout=300`,
      }),
      new commands.Run({
        name: 'Save test results',
        command: `mkdir -p ~/test-results/junit/
find . -type f -regex ".*/target/surefire-reports/.*xml" -exec cp {} ~/test-results/junit/ \\;`,
        when: 'always',
      }),
      new reusable.ReusedCommand(notifyOnFailureCmd),
      new reusable.ReusedCommand(saveMavenJobCacheCmd, { jobName: TestIntegrationJob.jobName }),
      new commands.StoreTestResults({
        path: '~/test-results',
      }),
    ];

    return new Job(TestIntegrationJob.jobName, executor, steps, {
      // What a plugin bump needs is a fraction of the suite: not worth setting up three machines.
      parallelism: selects ? 1 : 3,
    });
  }

  /**
   * Keeps the test classes that reach a bumped plugin, from the compiled classes, so nothing has to be
   * declared or maintained. Compiling here is not extra work: `Run tests` reuses the classes.
   */
  private static selectTests(bumpedPlugins: string[], coreVersion: string): commands.Run {
    return new commands.Run({
      name: 'Select the tests of the bumped plugins',
      command: `cd gravitee-apim-distribution/gravitee-apim-distribution-integration-tests
mvn --fail-fast -s ../../.gravitee.settings.xml test-compile dependency:build-classpath --no-transfer-progress -nsu${coreVersion} -Dskip.validation=true -Dgravitee.archrules.skip=true -Dmdep.includeScope=test -Dmdep.outputFile=/tmp/test-classpath
python3 ../../.circleci/scripts/select-integration-tests.py --classpath /tmp/test-classpath --output ${SELECTED_TESTS} ${bumpedPlugins.join(' ')}`,
    });
  }
}
