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
import { Config, Job, workflow } from '../../circleci-config';
import { BuildBackendJob, SetupJob, SonarCloudAnalysisJob, ValidateJob } from '../../jobs';
import { analysisJobFor, BACKEND_SUITES, suiteJobFor } from './analysed-projects';
import { checkGrapheneVersionsJob } from './check-graphene-versions-job';
import { CircleCIEnvironment } from '../../pipelines';
import { config } from '../../config';
import {
  shouldBuildBackend,
  shouldBuildGammaUI,
  shouldCheckAllFormatting,
  shouldCheckGrapheneVersions,
  shouldTestIntegrationTests,
} from './changed-files';
import { expandedJobNames, REPOSITORY_MATRICES, repositoryTestJobFor } from './repository-matrices';

/**
 * Setup, validation, the engine build and the per-module test suites.
 *
 * Returns both the jobs and the names a downstream gate should wait on: callers accumulate
 * the two lists in the order they contribute the groups, which is what keeps the emitted
 * job list and the `requires` list stable.
 */
export function backendJobs(
  dynamicConfig: Config,
  environment: CircleCIEnvironment,
  filterJobs: boolean,
): { jobs: workflow.WorkflowJob[]; requires: string[] } {
  const jobs: workflow.WorkflowJob[] = [];
  const requires: string[] = [];

  // The graphene check reads what `Build backend` assembles, and a change to the root package.json,
  // yarn.lock or the web libs calls for it without touching any Maven module.
  if (filterJobs && !shouldBuildBackend(environment.changedFiles) && !shouldCheckGrapheneVersions(environment.changedFiles)) {
    return { jobs, requires };
  }

  const setupJob = SetupJob.create(dynamicConfig);
  dynamicConfig.addJob(setupJob);

  const validateBackendJob = ValidateJob.create(
    dynamicConfig,
    environment,
    !filterJobs || shouldCheckAllFormatting(environment.changedFiles, environment),
  );
  dynamicConfig.addJob(validateBackendJob);

  // On a filtered pull request no image is built from the distributions. Two jobs still read them:
  // the integration tests need both, the graphene check only the Management API one.
  const runsIntegrationTests = !filterJobs || shouldTestIntegrationTests(environment.changedFiles);
  const checksGrapheneVersions = !filterJobs || shouldCheckGrapheneVersions(environment.changedFiles);
  const buildBackendJob = BuildBackendJob.create(dynamicConfig, environment, {
    gammaUi: !filterJobs || shouldBuildGammaUI(environment.changedFiles),
    managementApiDistribution: runsIntegrationTests || checksGrapheneVersions,
    gatewayDistribution: runsIntegrationTests,
  });
  dynamicConfig.addJob(buildBackendJob);

  jobs.push(
    new workflow.WorkflowJob(setupJob, { name: 'Setup', context: config.jobContext }),
    new workflow.WorkflowJob(validateBackendJob, {
      name: 'Validate backend',
      context: config.jobContext,
      requires: ['Setup'],
    }),
    new workflow.WorkflowJob(buildBackendJob, {
      name: 'Build backend',
      context: config.jobContext,
      requires: ['Validate backend'],
    }),
  );
  requires.push('Build backend');

  if (checksGrapheneVersions) {
    jobs.push(checkGrapheneVersionsJob(dynamicConfig, environment));
    requires.push('Check graphene versions');
  }

  // Created on the first project that survives the predicate: a pipeline that analyses nothing
  // must not emit an analysis job definition no workflow references.
  let sonarAnalysisJob: Job | undefined;

  BACKEND_SUITES.forEach((suite) => {
    if (filterJobs && !suite.predicate(environment.changedFiles, environment)) {
      return;
    }

    jobs.push(suiteJobFor(suite, dynamicConfig, environment));

    if (suite.sonar) {
      if (!sonarAnalysisJob) {
        sonarAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(sonarAnalysisJob);
      }
      jobs.push(analysisJobFor(suite, sonarAnalysisJob));
    }

    requires.push(suite.suiteName);
  });

  // Only a pull request narrows the matrices to what it changed; an unfiltered build leaves them
  // to the scheduled repositories_tests pipeline rather than run every subset at once.
  if (filterJobs) {
    REPOSITORY_MATRICES.forEach(({ engine, name, pullRequest }) => {
      if (!pullRequest?.when(environment.changedFiles, environment.changedVersionProperties ?? [])) {
        return;
      }
      jobs.push(
        new workflow.WorkflowJob(repositoryTestJobFor(engine, dynamicConfig, environment), {
          name,
          context: config.jobContext,
          requires: ['Build backend'],
          matrix: pullRequest.matrix,
        }),
      );
      requires.push(...expandedJobNames(name, pullRequest.matrix));
    });
  }

  return { jobs, requires };
}
