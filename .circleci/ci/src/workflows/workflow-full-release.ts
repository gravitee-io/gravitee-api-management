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
import {
  AikidoScanDockerImagesJob,
  BackendBuildAndPublishOnDownloadWebsiteJob,
  BuildDockerBackendImageJob,
  BuildDockerChainguardFipsImageJob,
  BuildDockerChainguardImageJob,
  BuildDockerWebUiImageJob,
  CloseJiraReleaseJob,
  ConsoleWebuiBuildJob,
  GammaWebuiBuildJob,
  PackageBundleJob,
  PortalWebuiBuildJob,
  PromoteReleaseJob,
  PublishReleaseJob,
  PublishRpmPackagesJob,
  ReleaseCommitAndPrepareNextVersionJob,
  ReleaseHelmJob,
  ReleaseNotesApimJob,
  SetupJob,
  SlackAnnouncementJob,
  TriggerApimApiDocsPipelineJob,
  TriggerSaasDockerImagesJob,
  UploadReleaseJob,
} from '../jobs';
import { CircleCIEnvironment } from '../pipelines';
import { parse, triggersSaasDockerImages } from '../utils';
import { config } from '../config';

export class FullReleaseWorkflow {
  private static workflowName = 'full_release';

  static create(dynamicConfig: Config, environment: CircleCIEnvironment) {
    const setupJob = SetupJob.create(dynamicConfig);
    dynamicConfig.addJob(setupJob);

    const slackAnnouncementJob = SlackAnnouncementJob.create(dynamicConfig);
    dynamicConfig.addJob(slackAnnouncementJob);

    const consoleWebuiBuildJob = ConsoleWebuiBuildJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(consoleWebuiBuildJob);

    const portalWebuiBuildJob = PortalWebuiBuildJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(portalWebuiBuildJob);

    const gammaWebuiBuildJob = GammaWebuiBuildJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(gammaWebuiBuildJob);

    const buildDockerWebUiImageJob = BuildDockerWebUiImageJob.create(dynamicConfig, environment, true);
    dynamicConfig.addJob(buildDockerWebUiImageJob);
    const buildDockerBackendImageJob = BuildDockerBackendImageJob.create(dynamicConfig, environment, true);
    dynamicConfig.addJob(buildDockerBackendImageJob);

    // Chainguard component images: published to Docker Hub (<version>-chainguard) like the
    // alpine/debian variants; the private azurecr base is pulled via a second login.
    const buildDockerChainguardImageJob = BuildDockerChainguardImageJob.create(dynamicConfig, environment, true);
    dynamicConfig.addJob(buildDockerChainguardImageJob);
    // FIPS component images: all components (gateway, management-api, portal, console, gamma),
    // published to the private Azure registry only (<version>-chainguard-fips), never Docker Hub.
    const buildDockerChainguardFipsImageJob = BuildDockerChainguardFipsImageJob.create(dynamicConfig, environment, true);
    dynamicConfig.addJob(buildDockerChainguardFipsImageJob);

    const backendBuildAndPublishOnDownloadWebsiteJob = BackendBuildAndPublishOnDownloadWebsiteJob.create(dynamicConfig, environment, true);
    dynamicConfig.addJob(backendBuildAndPublishOnDownloadWebsiteJob);

    const releaseCommitAndPrepareNextVersionJob = ReleaseCommitAndPrepareNextVersionJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(releaseCommitAndPrepareNextVersionJob);

    const packageBundleJob = PackageBundleJob.create(dynamicConfig, environment.graviteeioVersion, environment.isDryRun);
    dynamicConfig.addJob(packageBundleJob);

    const releaseHelmJob = ReleaseHelmJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(releaseHelmJob);

    const publishRpmPackagesJob = PublishRpmPackagesJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(publishRpmPackagesJob);

    const releaseNoteApimJob = ReleaseNotesApimJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(releaseNoteApimJob);

    const closeJiraReleaseJob = CloseJiraReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(closeJiraReleaseJob);

    const publishReleaseJob = PublishReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(publishReleaseJob);

    const uploadReleaseJob = UploadReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(uploadReleaseJob);

    const promoteReleaseJob = PromoteReleaseJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(promoteReleaseJob);

    // Until three newer lines are released: an older one is not deployed on SaaS any more. The line comes
    // from the version, since a release can be started from any branch.
    const { major, minor } = parse(environment.graviteeioVersion).version;
    const triggerSaas = triggersSaasDockerImages(`${major}.${minor}.x`, environment.releasedTags);
    const runTriggerSaasDockerImagesJob = TriggerSaasDockerImagesJob.create(environment, 'prod');
    if (triggerSaas) {
      dynamicConfig.addJob(runTriggerSaasDockerImagesJob);
    }

    const productImages = [
      `Build APIM Portal docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
      `Build APIM Console docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
      `Build APIM Management API docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
      `Build APIM Gateway docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
    ];
    // Without the SaaS trigger, the publication and the Helm chart wait on what the trigger itself would have waited on.
    const afterImagesPublished = triggerSaas ? ['Trigger SaaS Docker images creation'] : productImages;

    const triggerApimApiDocsPipelineJob = TriggerApimApiDocsPipelineJob.create(environment);
    dynamicConfig.addJob(triggerApimApiDocsPipelineJob);

    return new Workflow(FullReleaseWorkflow.workflowName, [
      // PREPARE
      new workflow.WorkflowJob(setupJob, { context: config.jobContext, name: 'Setup' }),
      new workflow.WorkflowJob(slackAnnouncementJob, {
        context: config.jobContext,
        name: 'Announce release is starting',
        message: `🚀 Starting APIM ${environment.graviteeioVersion} release!`,
        thread: 'release-started',
      }),

      // APIM Portal
      new workflow.WorkflowJob(portalWebuiBuildJob, {
        context: config.jobContext,
        name: 'Build APIM Portal',
        requires: ['Setup'],
      }),
      new workflow.WorkflowJob(buildDockerWebUiImageJob, {
        context: config.jobContext,
        name: `Build APIM Portal docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        requires: ['Build APIM Portal'],
        'apim-project': config.components.portal.project,
        'apim-project-workdir': config.components.portal.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.portal.image,
      }),

      // APIM Console
      new workflow.WorkflowJob(consoleWebuiBuildJob, {
        context: config.jobContext,
        name: 'Build APIM Console',
        requires: ['Setup'],
      }),
      new workflow.WorkflowJob(buildDockerWebUiImageJob, {
        context: config.jobContext,
        name: `Build APIM Console docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        requires: ['Build APIM Console'],
        'apim-project': config.components.console.project,
        'apim-project-workdir': config.components.console.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.console.image,
      }),

      // Gamma Console
      new workflow.WorkflowJob(gammaWebuiBuildJob, {
        context: config.jobContext,
        name: 'Build Gamma Console',
        requires: ['Setup'],
      }),
      new workflow.WorkflowJob(buildDockerWebUiImageJob, {
        context: config.jobContext,
        name: `Build Gamma Console docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        requires: ['Build Gamma Console'],
        'apim-project': config.components.gamma.project,
        'apim-project-workdir': config.components.gamma.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.gamma.image,
      }),

      // APIM Backend
      new workflow.WorkflowJob(backendBuildAndPublishOnDownloadWebsiteJob, {
        context: config.jobContext,
        name: 'Backend build and publish on download website',
        requires: ['Setup'],
      }),
      new workflow.WorkflowJob(buildDockerBackendImageJob, {
        context: config.jobContext,
        name: `Build APIM Management API docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        requires: ['Backend build and publish on download website'],
        'apim-project': config.components.managementApi.project,
        'apim-project-workdir': config.components.managementApi.workdir,
        'docker-context': 'gravitee-apim-rest-api-standalone/gravitee-apim-rest-api-standalone-distribution/target',
        'docker-image-name': config.components.managementApi.image,
      }),
      new workflow.WorkflowJob(buildDockerBackendImageJob, {
        context: config.jobContext,
        name: `Build APIM Gateway docker image for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        requires: ['Backend build and publish on download website'],
        'apim-project': config.components.gateway.project,
        'apim-project-workdir': config.components.gateway.workdir,
        'docker-context': 'gravitee-apim-gateway-standalone/gravitee-apim-gateway-standalone-distribution/target',
        'docker-image-name': config.components.gateway.image,
      }),

      // Chainguard component images (Docker Hub, <version>-chainguard)
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Portal chainguard docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Build APIM Portal'],
        'apim-project': config.components.portal.project,
        'apim-project-workdir': config.components.portal.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.portal.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Console chainguard docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Build APIM Console'],
        'apim-project': config.components.console.project,
        'apim-project-workdir': config.components.console.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.console.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build Gamma Console chainguard docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Build Gamma Console'],
        'apim-project': config.components.gamma.project,
        'apim-project-workdir': config.components.gamma.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.gamma.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Management API chainguard docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Backend build and publish on download website'],
        'apim-project': config.components.managementApi.project,
        'apim-project-workdir': config.components.managementApi.workdir,
        'docker-context': 'gravitee-apim-rest-api-standalone/gravitee-apim-rest-api-standalone-distribution/target',
        'docker-image-name': config.components.managementApi.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Gateway chainguard docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Backend build and publish on download website'],
        'apim-project': config.components.gateway.project,
        'apim-project-workdir': config.components.gateway.workdir,
        'docker-context': 'gravitee-apim-gateway-standalone/gravitee-apim-gateway-standalone-distribution/target',
        'docker-image-name': config.components.gateway.image,
      }),

      // Chainguard FIPS component images (Azure registry only, <version>-chainguard-fips).
      // Java components use the java-fips base; the UIs use the nginx-fips base.
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Management API chainguard-fips docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Backend build and publish on download website'],
        'apim-project': config.components.managementApi.project,
        'apim-project-workdir': config.components.managementApi.workdir,
        'docker-context': 'gravitee-apim-rest-api-standalone/gravitee-apim-rest-api-standalone-distribution/target',
        'docker-image-name': config.components.managementApi.image,
        'docker-fips-base-image': config.docker.fipsJavaBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Gateway chainguard-fips docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Backend build and publish on download website'],
        'apim-project': config.components.gateway.project,
        'apim-project-workdir': config.components.gateway.workdir,
        'docker-context': 'gravitee-apim-gateway-standalone/gravitee-apim-gateway-standalone-distribution/target',
        'docker-image-name': config.components.gateway.image,
        'docker-fips-base-image': config.docker.fipsJavaBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Portal chainguard-fips docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Build APIM Portal'],
        'apim-project': config.components.portal.project,
        'apim-project-workdir': config.components.portal.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.portal.image,
        'docker-fips-base-image': config.docker.fipsNginxBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Console chainguard-fips docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Build APIM Console'],
        'apim-project': config.components.console.project,
        'apim-project-workdir': config.components.console.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.console.image,
        'docker-fips-base-image': config.docker.fipsNginxBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build Gamma Console chainguard-fips docker image for APIM ${environment.graviteeioVersion}`,
        requires: ['Build Gamma Console'],
        'apim-project': config.components.gamma.project,
        'apim-project-workdir': config.components.gamma.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.gamma.image,
        'docker-fips-base-image': config.docker.fipsNginxBaseImage,
      }),

      // Commit and set next version
      new workflow.WorkflowJob(releaseCommitAndPrepareNextVersionJob, {
        context: config.jobContext,
        name: 'Commit and prepare next version',
        requires: ['Backend build and publish on download website', 'Build APIM Console', 'Build APIM Portal', 'Build Gamma Console'],
      }),

      // Package bundle
      new workflow.WorkflowJob(packageBundleJob, {
        context: config.jobContext,
        name: 'Package bundle',
        requires: ['Commit and prepare next version'],
      }),

      // Publish RPM Packages
      new workflow.WorkflowJob(publishRpmPackagesJob, {
        context: config.jobContext,
        name: `Build and push RPM packages for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        requires: ['Package bundle'],
      }),

      ...(triggerSaas
        ? [
            new workflow.WorkflowJob(runTriggerSaasDockerImagesJob, {
              context: [...config.jobContext, 'keeper-orb-publishing'],
              name: 'Trigger SaaS Docker images creation',
              requires: productImages,
            }),
          ]
        : []),

      // Publish release
      new workflow.WorkflowJob(publishReleaseJob, {
        context: config.jobContext,
        name: 'Publish release',
        requires: afterImagesPublished,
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

      // Trigger gravitee-apim-api-docs ingestion (fire-and-forget; the docs
      // pipeline resolves the jars from the Azure feed on its side).
      new workflow.WorkflowJob(triggerApimApiDocsPipelineJob, {
        context: [...config.jobContext, 'keeper-orb-publishing'],
        name: 'Trigger APIM API docs ingestion',
        requires: ['Upload the release to the Azure feed'],
      }),

      // Release Helm chart
      new workflow.WorkflowJob(releaseHelmJob, {
        context: config.jobContext,
        name: 'Release Helm Chart',
        requires: afterImagesPublished,
      }),

      // Create Release note pull request
      new workflow.WorkflowJob(releaseNoteApimJob, {
        context: config.jobContext,
        name: 'Create release note pull request',
        requires: [
          'Release Helm Chart',
          `Build and push RPM packages for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        ],
      }),

      // Notify APIM team
      new workflow.WorkflowJob(slackAnnouncementJob, {
        context: config.jobContext,
        name: 'Announce release is completed',
        message: `🎆 APIM - ${environment.graviteeioVersion} released!`,
        thread: 'release-completed',
        requires: [
          'Upload the release to the Azure feed',
          'Release Helm Chart',
          'Trigger APIM API docs ingestion',
          `Build and push RPM packages for APIM ${environment.graviteeioVersion}${environment.isDryRun ? ' - Dry Run' : ''}`,
        ],
      }),

      // Close the version in Jira and open the next one, then report in the thread of the announcement above. That
      // announcement already waits on Helm and RPM; a failed changelog does not hold either back.
      new workflow.WorkflowJob(closeJiraReleaseJob, {
        context: config.jobContext,
        name: 'Close the release in Jira',
        requires: ['Announce release is completed'],
      }),

      // Aikido image scans, once every image they cover has been pushed
      ...AikidoScanDockerImagesJob.workflowJobs(dynamicConfig, environment, true, ` for APIM ${environment.graviteeioVersion}`),
    ]);
  }
}
