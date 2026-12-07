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
import { Config, workflow } from '../../circleci-config';
import {
  AikidoScanDockerImagesJob,
  DeployOnAzureJob,
  DeployOnNextGenIntegrationJob,
  nextGenControlPlaneId,
  PublishJob,
  ReleaseHelmJob,
  TriggerSaasDockerImagesJob,
} from '../../jobs';
import { CircleCIEnvironment } from '../../pipelines';
import { isAihubBranch, triggersSaasDockerImages } from '../../utils';
import { config } from '../../config';

/**
 * What a push to a default or release branch does on top of refreshing the environment:
 * publish the snapshots, hand the images to the SaaS pipeline, and roll the deployments.
 *
 * The publications used to wait on the six per-module test jobs. Those jobs no longer run on
 * this path — a pull request has already run them, on the scope its changes could affect — so
 * they wait on the build instead. The trade is deliberate: what reaches the environment and the
 * snapshot repositories has been tested before merge, not after it.
 */
export function publishAndDeployJobs(dynamicConfig: Config, environment: CircleCIEnvironment): workflow.WorkflowJob[] {
  const publishSnapshotJob = PublishJob.create(dynamicConfig, environment);
  dynamicConfig.addJob(publishSnapshotJob);

  const releaseHelmDryRunJob = ReleaseHelmJob.create(dynamicConfig, environment);
  dynamicConfig.addJob(releaseHelmDryRunJob);

  const deployOnAzureJob = DeployOnAzureJob.create(dynamicConfig, environment);
  dynamicConfig.addJob(deployOnAzureJob);

  const controlPlaneId = nextGenControlPlaneId(environment);
  const deployOnNextGenIntegrationJob = controlPlaneId
    ? DeployOnNextGenIntegrationJob.create(dynamicConfig, environment, controlPlaneId)
    : undefined;
  if (deployOnNextGenIntegrationJob) {
    dynamicConfig.addJob(deployOnNextGenIntegrationJob);
  }

  // Master and the three newest released lines only: nothing deploys an older line on SaaS.
  const triggerSaas = triggersSaasDockerImages(environment.branch, environment.releasedTags);
  const runTriggerSaasDockerImagesJob = TriggerSaasDockerImagesJob.create({ ...environment, isDryRun: false }, 'dev');
  if (triggerSaas) {
    dynamicConfig.addJob(runTriggerSaasDockerImagesJob);
  }

  // What the cluster and the SaaS actually pull. The deployment is a rollout restart: it never names
  // a tag, so it cannot fail on an image that was not pushed yet — the pods come back up on whatever
  // the tag pointed at before. The standard variants are absent on purpose: they are built for
  // the end-to-end suites, not for these environments.
  const environmentImages = [
    'Build APIM Management API chainguard docker image',
    'Build APIM Gateway chainguard docker image',
    'Build APIM Console chainguard docker image',
    'Build APIM Portal chainguard docker image',
    'Build Gamma Console chainguard docker image',
  ];

  return [
    ...(triggerSaas
      ? [
          new workflow.WorkflowJob(runTriggerSaasDockerImagesJob, {
            context: [...config.jobContext, 'keeper-orb-publishing'],
            name: 'Trigger SaaS Chainguard Docker images creation',
            requires: environmentImages,
          }),
        ]
      : []),
    new workflow.WorkflowJob(releaseHelmDryRunJob, {
      name: 'Publish Helm chart (internal repo)',
      context: config.jobContext,
      // Without the SaaS trigger, the chart waits on what the trigger itself would have waited on.
      requires: triggerSaas ? ['Trigger SaaS Chainguard Docker images creation'] : environmentImages,
    }),
    new workflow.WorkflowJob(publishSnapshotJob, {
      name: 'Publish snapshot',
      context: config.jobContext,
      requires: ['Build backend'],
    }),
    // aihub has no namespace on the cluster: its environment is the SaaS one.
    ...(isAihubBranch(environment.branch)
      ? []
      : [
          new workflow.WorkflowJob(deployOnAzureJob, {
            name: 'Deploy on Azure cluster',
            context: config.jobContext,
            requires: environmentImages,
          }),
        ]),
    ...(deployOnNextGenIntegrationJob
      ? [
          new workflow.WorkflowJob(deployOnNextGenIntegrationJob, {
            name: 'Deploy on NextGen Integration environment',
            context: config.jobContext,
            requires: ['Publish Helm chart (internal repo)'],
          }),
        ]
      : []),

    ...AikidoScanDockerImagesJob.workflowJobs(dynamicConfig, environment, false, ''),
  ];
}
