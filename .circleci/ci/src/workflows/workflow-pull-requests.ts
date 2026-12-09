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
import { commands, Config, Job, workflow, Workflow } from '@circleci/circleci-config-sdk';

import { CircleCIEnvironment } from '../pipelines';
import { isE2EBranch, isMasterBranch, isSupportBranchOrMaster, triggersSaasDockerImages } from '../utils';
import { config } from '../config';
import { BaseExecutor } from '../executors';
import {
  AikidoScanDockerImagesJob,
  BuildBackendJob,
  BuildDockerBackendImageJob,
  BuildDockerChainguardFipsImageJob,
  BuildDockerChainguardImageJob,
  BuildDockerWebUiImageJob,
  // CommunityBuildBackendJob, // suspended, see communityBuildJob below
  ConsoleWebuiBuildJob,
  DangerJsJob,
  DeployOnAzureJob,
  DeployOnNextGenIntegrationJob,
  E2ECypressJob,
  E2EGenerateSDKJob,
  E2ELintBuildJob,
  E2ETestJob,
  PerfLintBuildJob,
  PortalWebuiBuildJob,
  PublishJob,
  ReleaseHelmJob,
  SetupJob,
  SonarCloudAnalysisJob,
  TestApimChartsJob,
  TestDefinitionJob,
  TestGatewayJob,
  TestIntegrationJob,
  TestPluginJob,
  TestReporterJob,
  TestRepositoryJob,
  TestRestApiJob,
  TriggerSaasDockerImagesJob,
  ValidateJob,
  NxFormatCheckJob,
  WebuiLintTestJob,
  GammaWebuiBuildJob,
} from '../jobs';
import { orbs } from '../orbs';
import { expandedJobNames, REPOSITORY_MATRICES, repositoryTestJobFor } from './repository-matrices';

export class PullRequestsWorkflow {
  static create(dynamicConfig: Config, environment: CircleCIEnvironment): Workflow {
    let jobs: workflow.WorkflowJob[] = [];
    const shouldBuildDockerImages: boolean = isSupportBranchOrMaster(environment.branch) || isE2EBranch(environment.branch);
    // Needed to publish helm chart in internal repository
    environment.isDryRun = true;
    if (isSupportBranchOrMaster(environment.branch)) {
      jobs.push(
        ...this.getCommonJobs(dynamicConfig, environment, false, false, shouldBuildDockerImages),
        ...this.getE2EJobs(dynamicConfig, environment),
        ...(shouldBuildDockerImages ? this.getChainguardFipsJobs(dynamicConfig, environment) : []),
        ...this.getMasterAndSupportJobs(dynamicConfig, environment),
      );
    } else if (isE2EBranch(environment.branch)) {
      jobs.push(
        ...this.getCommonJobs(dynamicConfig, environment, false, true, shouldBuildDockerImages),
        ...this.getE2EJobs(dynamicConfig, environment),
      );
    } else {
      jobs = this.getCommonJobs(dynamicConfig, environment, true, true, shouldBuildDockerImages);
    }
    return new Workflow('pull_requests', jobs);
  }

  private static getCommonJobs(
    dynamicConfig: Config,
    environment: CircleCIEnvironment,
    filterJobs: boolean,
    addValidationJob: boolean,
    shouldBuildDockerImages: boolean,
  ): workflow.WorkflowJob[] {
    const modules = changedModules(environment.changedFiles);
    dynamicConfig.importOrb(orbs.keeper);

    const dangerJSJob = DangerJsJob.create(dynamicConfig);
    dynamicConfig.addJob(dangerJSJob);

    const jobs: workflow.WorkflowJob[] = [
      new workflow.WorkflowJob(dangerJSJob, {
        name: 'Run Danger JS',
        context: config.jobContext,
      }),
    ];
    const requires: string[] = [];

    if (!filterJobs || shouldBuildHelm(modules)) {
      const apimChartsTestJob = TestApimChartsJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(apimChartsTestJob);
      jobs.push(
        new workflow.WorkflowJob(apimChartsTestJob, {
          name: 'Helm Chart - Lint & Test',
          context: config.jobContext,
        }),
      );

      requires.push('Helm Chart - Lint & Test');
    }

    if (!filterJobs || shouldBuildBackend(modules)) {
      const setupJob = SetupJob.create(dynamicConfig);
      dynamicConfig.addJob(setupJob);

      const validateBackendJob = ValidateJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(validateBackendJob);

      const buildBackendJob = BuildBackendJob.create(dynamicConfig, environment);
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

      if (!filterJobs || shouldTestDefinition(modules)) {
        const testDefinitionJob = TestDefinitionJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(testDefinitionJob);

        const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(sonarCloudAnalysisJob);

        jobs.push(
          new workflow.WorkflowJob(testDefinitionJob, {
            name: 'Test definition',
            context: config.jobContext,
            requires: ['Build backend'],
          }),
          new workflow.WorkflowJob(sonarCloudAnalysisJob, {
            name: 'Sonar - gravitee-apim-definition',
            context: config.jobContext,
            requires: ['Test definition'],
            working_directory: 'gravitee-apim-definition',
            cache_type: 'backend',
          }),
        );
        requires.push('Test definition');
      }

      if (!filterJobs || shouldTestGateway(modules)) {
        const testGatewayJob = TestGatewayJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(testGatewayJob);

        const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(sonarCloudAnalysisJob);

        jobs.push(
          new workflow.WorkflowJob(testGatewayJob, {
            name: 'Test gateway',
            context: config.jobContext,
            requires: ['Build backend'],
          }),
          new workflow.WorkflowJob(sonarCloudAnalysisJob, {
            name: 'Sonar - gravitee-apim-gateway',
            context: config.jobContext,
            requires: ['Test gateway'],
            working_directory: 'gravitee-apim-gateway',
            cache_type: 'backend',
          }),
        );
        requires.push('Test gateway');
      }

      if (!filterJobs || shouldTestRestApi(modules)) {
        const testRestApiJob = TestRestApiJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(testRestApiJob);

        const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(sonarCloudAnalysisJob);

        jobs.push(
          new workflow.WorkflowJob(testRestApiJob, {
            name: 'Test rest-api',
            context: config.jobContext,
            requires: ['Build backend'],
          }),
          new workflow.WorkflowJob(sonarCloudAnalysisJob, {
            name: 'Sonar - gravitee-apim-rest-api',
            context: config.jobContext,
            requires: ['Test rest-api'],
            working_directory: 'gravitee-apim-rest-api',
            cache_type: 'backend',
          }),
        );
        requires.push('Test rest-api');
      }

      if (!filterJobs || shouldTestIntegrationTests(modules)) {
        // Force validation workflow in case only integration tests have change
        // addValidationJob = true;
        const testIntegrationJob = TestIntegrationJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(testIntegrationJob);

        jobs.push(
          new workflow.WorkflowJob(testIntegrationJob, {
            name: 'Integration tests',
            context: config.jobContext,
            requires: ['Build backend'],
          }),
        );
        requires.push('Integration tests');
      }

      if (!filterJobs || shouldTestPlugin(modules)) {
        const testPluginsJob = TestPluginJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(testPluginsJob);

        const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(sonarCloudAnalysisJob);

        jobs.push(
          new workflow.WorkflowJob(testPluginsJob, {
            name: 'Test plugins',
            context: config.jobContext,
            requires: ['Build backend'],
          }),
          new workflow.WorkflowJob(sonarCloudAnalysisJob, {
            name: 'Sonar - gravitee-apim-plugin',
            context: config.jobContext,
            requires: ['Test plugins'],
            working_directory: 'gravitee-apim-plugin',
            cache_type: 'backend',
          }),
        );
        requires.push('Test plugins');
      }

      if (!filterJobs || shouldTestReporter(modules)) {
        const testReporterJob = TestReporterJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(testReporterJob);

        const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(sonarCloudAnalysisJob);

        jobs.push(
          new workflow.WorkflowJob(testReporterJob, {
            name: 'Test reporters',
            context: config.jobContext,
            requires: ['Build backend'],
          }),
          new workflow.WorkflowJob(sonarCloudAnalysisJob, {
            name: 'Sonar - gravitee-apim-reporter',
            context: config.jobContext,
            requires: ['Test reporters'],
            working_directory: 'gravitee-apim-reporter',
            cache_type: 'backend',
          }),
        );
        requires.push('Test reporters');
      }

      if (!filterJobs || shouldTestRepository(modules)) {
        const testRepositoryJob = TestRepositoryJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(testRepositoryJob);

        const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
        dynamicConfig.addJob(sonarCloudAnalysisJob);

        jobs.push(
          new workflow.WorkflowJob(testRepositoryJob, {
            name: 'Test repository',
            context: config.jobContext,
            requires: ['Build backend'],
          }),
          new workflow.WorkflowJob(sonarCloudAnalysisJob, {
            name: 'Sonar - gravitee-apim-repository',
            context: config.jobContext,
            requires: ['Test repository'],
            working_directory: 'gravitee-apim-repository',
            cache_type: 'backend',
          }),
        );
        requires.push('Test repository');
      }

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
    }

    // Format check (Prettier) for all frontend projects
    if (
      !filterJobs ||
      shouldBuildWebuiLibs(modules) ||
      shouldBuildConsole(modules) ||
      shouldBuildPortalNext(modules) ||
      shouldBuildPortal(modules) ||
      shouldBuildGammaUI(modules)
    ) {
      const formatCheckJob = NxFormatCheckJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(formatCheckJob);
      jobs.push(
        new workflow.WorkflowJob(formatCheckJob, {
          name: 'Check prettier formatting for nx projects',
          context: config.jobContext,
        }),
      );
      requires.push('Check prettier formatting for nx projects');
    }

    // Lint & Test APIM Libs
    if (!filterJobs || shouldBuildWebuiLibs(modules)) {
      const webuiLibsLintTestJob = WebuiLintTestJob.createNxLibs(dynamicConfig, environment);
      dynamicConfig.addJob(webuiLibsLintTestJob);
      jobs.push(
        new workflow.WorkflowJob(webuiLibsLintTestJob, {
          name: 'Lint & test APIM Libs',
          context: config.jobContext,
        }),
      );
      requires.push('Lint & test APIM Libs');
    }

    if (!filterJobs || shouldBuildConsole(modules)) {
      const webuiLintTestJob = WebuiLintTestJob.createNx(dynamicConfig, environment);
      dynamicConfig.addJob(webuiLintTestJob);

      const consoleWebuiBuildJob = ConsoleWebuiBuildJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(consoleWebuiBuildJob);

      const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(sonarCloudAnalysisJob);

      jobs.push(
        new workflow.WorkflowJob(webuiLintTestJob, {
          name: 'Lint & test APIM Console',
          context: config.jobContext,
          'apim-ui-project-workdir': config.components.console.workdir,
          'nx-project': 'console',
          resource_class: 'xlarge',
          'max-workers': '7',
        }),
        new workflow.WorkflowJob(consoleWebuiBuildJob, {
          name: 'Build APIM Console',
          context: config.jobContext,
        }),
      );
      requires.push('Lint & test APIM Console', 'Build APIM Console');

      if (shouldBuildDockerImages) {
        const buildDockerWebUiImageJob = BuildDockerWebUiImageJob.create(dynamicConfig, environment, false);
        dynamicConfig.addJob(buildDockerWebUiImageJob);

        jobs.push(
          new workflow.WorkflowJob(buildDockerWebUiImageJob, {
            context: config.jobContext,
            name: `Build APIM Console docker image`,
            requires: ['Build APIM Console'],
            'apim-project': config.components.console.project,
            'apim-project-workdir': config.components.console.workdir,
            'docker-context': '.',
            'docker-image-name': config.components.console.image,
          }),
        );
        requires.push('Build APIM Console docker image');
      }

      jobs.push(
        new workflow.WorkflowJob(sonarCloudAnalysisJob, {
          name: 'Sonar - gravitee-apim-console-webui',
          context: config.jobContext,
          requires: ['Lint & test APIM Console'],
          working_directory: config.components.console.project,
          cache_type: 'frontend',
        }),
      );
    }

    // Lint & Test APIM Portal Next
    if (!filterJobs || shouldBuildPortalNext(modules)) {
      const webuiLintTestJobNx = WebuiLintTestJob.createNx(dynamicConfig, environment);
      dynamicConfig.addJob(webuiLintTestJobNx);

      const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(sonarCloudAnalysisJob);

      jobs.push(
        new workflow.WorkflowJob(webuiLintTestJobNx, {
          name: 'Lint & test APIM Portal Next',
          context: config.jobContext,
          'apim-ui-project-workdir': config.components.portal.next.project,
          'nx-project': 'portal-next',
          'max-workers': '2',
        }),
        new workflow.WorkflowJob(sonarCloudAnalysisJob, {
          name: 'Sonar - gravitee-apim-portal-webui-next',
          context: config.jobContext,
          requires: ['Lint & test APIM Portal Next'],
          working_directory: config.components.portal.next.project,
          cache_type: 'frontend',
        }),
      );
      requires.push('Lint & test APIM Portal Next');
    }

    if (!filterJobs || shouldBuildPortal(modules)) {
      const webuiLintTestJob = WebuiLintTestJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(webuiLintTestJob);

      const sonarCloudAnalysisJob = SonarCloudAnalysisJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(sonarCloudAnalysisJob);

      jobs.push(
        new workflow.WorkflowJob(webuiLintTestJob, {
          name: 'Lint & test APIM Portal',
          context: config.jobContext,
          'apim-ui-project': config.components.portal.project,
          'apim-ui-project-workdir': config.components.portal.workdir,
          resource_class: 'large',
        }),
      );
      requires.push('Lint & test APIM Portal');

      jobs.push(
        new workflow.WorkflowJob(sonarCloudAnalysisJob, {
          name: 'Sonar - gravitee-apim-portal-webui',
          context: config.jobContext,
          requires: ['Lint & test APIM Portal'],
          working_directory: config.components.portal.workdir,
          cache_type: 'frontend',
        }),
      );
    }

    if (!filterJobs || shouldBuildPortal(modules) || shouldBuildPortalNext(modules)) {
      const portalWebuiBuildJob = PortalWebuiBuildJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(portalWebuiBuildJob);
      jobs.push(
        new workflow.WorkflowJob(portalWebuiBuildJob, {
          name: 'Build APIM Portal',
          context: config.jobContext,
        }),
      );

      requires.push('Build APIM Portal');

      if (shouldBuildDockerImages) {
        const buildDockerWebUiImageJob = BuildDockerWebUiImageJob.create(dynamicConfig, environment, false);
        dynamicConfig.addJob(buildDockerWebUiImageJob);

        jobs.push(
          new workflow.WorkflowJob(buildDockerWebUiImageJob, {
            context: config.jobContext,
            name: `Build APIM Portal docker image`,
            requires: ['Build APIM Portal'],
            'apim-project': config.components.portal.project,
            'apim-project-workdir': config.components.portal.workdir,
            'docker-context': '.',
            'docker-image-name': config.components.portal.image,
          }),
        );
        requires.push('Build APIM Portal docker image');
      }
    }

    if (!filterJobs || shouldBuildGammaUI(modules)) {
      const webuiLintTestJob = WebuiLintTestJob.createNx(dynamicConfig, environment);
      dynamicConfig.addJob(webuiLintTestJob);

      const gammaWebuiBuildJob = GammaWebuiBuildJob.create(dynamicConfig, environment);
      dynamicConfig.addJob(gammaWebuiBuildJob);

      jobs.push(
        new workflow.WorkflowJob(webuiLintTestJob, {
          name: 'Lint & test Gamma Console',
          context: config.jobContext,
          'apim-ui-project-workdir': config.components.gamma.workdir,
          'nx-project': 'gamma-console',
          resource_class: 'xlarge',
          'max-workers': '4',
        }),
        new workflow.WorkflowJob(gammaWebuiBuildJob, {
          name: 'Build Gamma Console',
          context: config.jobContext,
        }),
      );

      requires.push('Lint & test Gamma Console', 'Build Gamma Console');

      if (shouldBuildDockerImages) {
        const buildDockerWebUiImageJob = BuildDockerWebUiImageJob.create(dynamicConfig, environment, false);
        dynamicConfig.addJob(buildDockerWebUiImageJob);

        jobs.push(
          new workflow.WorkflowJob(buildDockerWebUiImageJob, {
            context: config.jobContext,
            name: `Build Gamma Console docker image`,
            requires: ['Build Gamma Console'],
            'apim-project': config.components.gamma.project,
            'apim-project-workdir': config.components.gamma.workdir,
            'docker-context': '.',
            'docker-image-name': config.components.gamma.image,
          }),
        );
        requires.push('Build Gamma Console docker image');
      }
    }

    // Force validation workflow in case only distribution pom.xml has changed
    if (!requires.includes('Build backend') && modules.some((file) => file.includes('gravitee-apim-distribution'))) {
      addValidationJob = true;
      requires.push('Build backend');
    }

    // compute check-workflow job
    // This is the required status check on master and on the support branches. It only aggregates
    // what ran, so with nothing to wait for it must still post, alone and green.
    if (addValidationJob) {
      const checkWorkflowJob = new Job('job-validate-workflow-status', BaseExecutor.create('small'), [
        new commands.Run({
          name: 'Check workflow jobs',
          command: 'echo "Congratulations! If you can read this, everything is OK"',
        }),
      ]);
      dynamicConfig.addJob(checkWorkflowJob);
      jobs.push(
        new workflow.WorkflowJob(
          checkWorkflowJob,
          requires.length > 0 ? { name: 'Validate workflow status', requires } : { name: 'Validate workflow status' },
        ),
      );
    }

    return jobs;
  }

  // FIPS product images built on support-branch/master PRs, pushed to the private Azure
  // registry. Java components use the java-fips base; the UIs (nginx) use the nginx-fips base.
  // Relies on the 'Build backend' / 'Build APIM Console|Portal', 'Build Gamma Console' jobs
  // from getCommonJobs.
  private static getChainguardFipsJobs(dynamicConfig: Config, environment: CircleCIEnvironment): workflow.WorkflowJob[] {
    const buildDockerChainguardFipsImageJob = BuildDockerChainguardFipsImageJob.create(dynamicConfig, environment, false);
    dynamicConfig.addJob(buildDockerChainguardFipsImageJob);

    return [
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Management API chainguard-fips docker image`,
        requires: ['Build backend'],
        'apim-project': config.components.managementApi.project,
        'apim-project-workdir': config.components.managementApi.workdir,
        'docker-context': 'gravitee-apim-rest-api-standalone/gravitee-apim-rest-api-standalone-distribution/target',
        'docker-image-name': config.components.managementApi.image,
        'docker-fips-base-image': config.docker.fipsJavaBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Gateway chainguard-fips docker image`,
        requires: ['Build backend'],
        'apim-project': config.components.gateway.project,
        'apim-project-workdir': config.components.gateway.workdir,
        'docker-context': 'gravitee-apim-gateway-standalone/gravitee-apim-gateway-standalone-distribution/target',
        'docker-image-name': config.components.gateway.image,
        'docker-fips-base-image': config.docker.fipsJavaBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Console chainguard-fips docker image`,
        requires: ['Build APIM Console'],
        'apim-project': config.components.console.project,
        'apim-project-workdir': config.components.console.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.console.image,
        'docker-fips-base-image': config.docker.fipsNginxBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build APIM Portal chainguard-fips docker image`,
        requires: ['Build APIM Portal'],
        'apim-project': config.components.portal.project,
        'apim-project-workdir': config.components.portal.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.portal.image,
        'docker-fips-base-image': config.docker.fipsNginxBaseImage,
      }),
      new workflow.WorkflowJob(buildDockerChainguardFipsImageJob, {
        context: config.jobContext,
        name: `Build Gamma Console chainguard-fips docker image`,
        requires: ['Build Gamma Console'],
        'apim-project': config.components.gamma.project,
        'apim-project-workdir': config.components.gamma.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.gamma.image,
        'docker-fips-base-image': config.docker.fipsNginxBaseImage,
      }),
    ];
  }

  private static getE2EJobs(dynamicConfig: Config, environment: CircleCIEnvironment): workflow.WorkflowJob[] {
    const buildDockerBackendImageJob = BuildDockerBackendImageJob.create(dynamicConfig, environment, false);
    dynamicConfig.addJob(buildDockerBackendImageJob);

    const e2eGenerateSdkJob = E2EGenerateSDKJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(e2eGenerateSdkJob);

    const e2eLintBuildJob = E2ELintBuildJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(e2eLintBuildJob);

    const e2eTestJob = E2ETestJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(e2eTestJob);

    const e2eCypressJob = E2ECypressJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(e2eCypressJob);

    const perfLintBuildJob = PerfLintBuildJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(perfLintBuildJob);

    return [
      new workflow.WorkflowJob(buildDockerBackendImageJob, {
        context: config.jobContext,
        name: `Build APIM Management API docker image`,
        requires: ['Build backend'],
        'apim-project': config.components.managementApi.project,
        'apim-project-workdir': config.components.managementApi.workdir,
        'docker-context': 'gravitee-apim-rest-api-standalone/gravitee-apim-rest-api-standalone-distribution/target',
        'docker-image-name': config.components.managementApi.image,
      }),
      new workflow.WorkflowJob(buildDockerBackendImageJob, {
        context: config.jobContext,
        name: `Build APIM Gateway docker image`,
        requires: ['Build backend'],
        'apim-project': config.components.gateway.project,
        'apim-project-workdir': config.components.gateway.workdir,
        'docker-context': 'gravitee-apim-gateway-standalone/gravitee-apim-gateway-standalone-distribution/target',
        'docker-image-name': config.components.gateway.image,
      }),

      new workflow.WorkflowJob(e2eGenerateSdkJob, {
        context: config.jobContext,
        name: 'Generate e2e tests SDK',
        requires: ['Build backend'],
      }),
      new workflow.WorkflowJob(e2eLintBuildJob, {
        context: config.jobContext,
        name: 'Lint & Build APIM e2e',
        requires: ['Generate e2e tests SDK'],
      }),
      new workflow.WorkflowJob(perfLintBuildJob, {
        context: config.jobContext,
        name: 'Lint & Build APIM perf',
        requires: ['Generate e2e tests SDK'],
      }),
      new workflow.WorkflowJob(e2eTestJob, {
        context: config.jobContext,
        name: 'E2E - << matrix.execution_mode >> - << matrix.database >>',
        requires: ['Lint & Build APIM e2e', 'Build APIM Management API docker image', 'Build APIM Gateway docker image'],
        matrix: {
          execution_mode: ['v3', 'v4-emulation-engine'],
          database: ['mongo', 'jdbc', 'bridge'],
        },
      }),
      new workflow.WorkflowJob(e2eCypressJob, {
        context: config.jobContext,
        name: 'Run Cypress UI tests',
        requires: [
          'Lint & Build APIM e2e',
          'Build APIM Management API docker image',
          'Build APIM Gateway docker image',
          'Build APIM Console docker image',
          'Build APIM Portal docker image',
        ],
      }),
    ];
  }

  private static getMasterAndSupportJobs(dynamicConfig: Config, environment: CircleCIEnvironment): workflow.WorkflowJob[] {
    // Suspended: a build without credentials can no longer resolve the private artifacts.
    // To bring it back, restore the import above and uncomment the two lines here and the job entry below.
    // const communityBuildJob = CommunityBuildBackendJob.create(dynamicConfig, environment);
    // dynamicConfig.addJob(communityBuildJob);

    const publishSnapshotJob = PublishJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(publishSnapshotJob);

    const releaseHelmDryRunJob = ReleaseHelmJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(releaseHelmDryRunJob);

    const deployOnAzureJob = DeployOnAzureJob.create(dynamicConfig, environment);
    dynamicConfig.addJob(deployOnAzureJob);

    const deployOnNextGenIntegrationJob = DeployOnNextGenIntegrationJob.create(dynamicConfig, environment);
    if (isMasterBranch(environment.branch)) {
      dynamicConfig.addJob(deployOnNextGenIntegrationJob);
    }

    // Master and the three newest released lines only: nothing deploys an older line on SaaS.
    const triggerSaas = triggersSaasDockerImages(environment.branch, environment.releasedTags);
    const runTriggerSaasDockerImagesJob = TriggerSaasDockerImagesJob.create(
      {
        ...environment,
        isDryRun: false,
      },
      'dev',
    );
    if (triggerSaas) {
      dynamicConfig.addJob(runTriggerSaasDockerImagesJob);
    }

    const productImages = [
      'Build APIM Management API docker image',
      'Build APIM Gateway docker image',
      'Build APIM Console docker image',
      'Build APIM Portal docker image',
    ];

    const buildDockerChainguardImageJob = BuildDockerChainguardImageJob.create(dynamicConfig, environment, false);
    dynamicConfig.addJob(buildDockerChainguardImageJob);

    return [
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Management API chainguard docker image`,
        requires: ['Build backend'],
        'apim-project': config.components.managementApi.project,
        'apim-project-workdir': config.components.managementApi.workdir,
        'docker-context': 'gravitee-apim-rest-api-standalone/gravitee-apim-rest-api-standalone-distribution/target',
        'docker-image-name': config.components.managementApi.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Gateway chainguard docker image`,
        requires: ['Build backend'],
        'apim-project': config.components.gateway.project,
        'apim-project-workdir': config.components.gateway.workdir,
        'docker-context': 'gravitee-apim-gateway-standalone/gravitee-apim-gateway-standalone-distribution/target',
        'docker-image-name': config.components.gateway.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Console chainguard docker image`,
        requires: ['Build APIM Console'],
        'apim-project': config.components.console.project,
        'apim-project-workdir': config.components.console.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.console.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build APIM Portal chainguard docker image`,
        requires: ['Build APIM Portal'],
        'apim-project': config.components.portal.project,
        'apim-project-workdir': config.components.portal.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.portal.image,
      }),
      new workflow.WorkflowJob(buildDockerChainguardImageJob, {
        context: config.jobContext,
        name: `Build Gamma Console chainguard docker image`,
        requires: ['Build Gamma Console'],
        'apim-project': config.components.gamma.project,
        'apim-project-workdir': config.components.gamma.workdir,
        'docker-context': '.',
        'docker-image-name': config.components.gamma.image,
      }),
      // Suspended, see communityBuildJob above.
      // new workflow.WorkflowJob(communityBuildJob, {
      //   name: 'Check build as Community user',
      //   context: config.jobContext,
      // }),
      ...(triggerSaas
        ? [
            new workflow.WorkflowJob(runTriggerSaasDockerImagesJob, {
              context: [...config.jobContext, 'keeper-orb-publishing'],
              name: 'Trigger SaaS Docker images creation',
              requires: productImages,
            }),
          ]
        : []),
      new workflow.WorkflowJob(releaseHelmDryRunJob, {
        name: 'Publish Helm chart (internal repo)',
        context: config.jobContext,
        // Without the SaaS trigger, the chart waits on what the trigger itself would have waited on.
        requires: triggerSaas ? ['Trigger SaaS Docker images creation'] : productImages,
      }),
      new workflow.WorkflowJob(publishSnapshotJob, {
        name: 'Publish snapshot',
        context: config.jobContext,
        requires: ['Test definition', 'Test gateway', 'Test plugins', 'Test reporters', 'Test repository', 'Test rest-api'],
      }),
      new workflow.WorkflowJob(deployOnAzureJob, {
        name: 'Deploy on Azure cluster',
        context: config.jobContext,
        requires: [
          'Test definition',
          'Test gateway',
          'Test plugins',
          'Test reporters',
          'Test repository',
          'Test rest-api',
          'Build APIM Management API docker image',
          'Build APIM Gateway docker image',
          'Build APIM Console docker image',
          'Build APIM Portal docker image',
        ],
      }),
      ...(isMasterBranch(environment.branch)
        ? [
            new workflow.WorkflowJob(deployOnNextGenIntegrationJob, {
              name: 'Deploy on NextGen Integration environment',
              context: config.jobContext,
              requires: ['Trigger SaaS Docker images creation', 'Publish Helm chart (internal repo)'],
            }),
          ]
        : []),

      // Aikido image scans, once every image they cover has been pushed
      ...AikidoScanDockerImagesJob.workflowJobs(dynamicConfig, environment, false, ''),
    ];
  }
}

/**
 * The top-level directories a change touches. Every rule below matches identifiers as substrings,
 * so it runs on these rather than on full paths, where a nested `package.json` or `.gitignore`
 * would wake the whole product.
 */
function changedModules(changedFiles: string[]): string[] {
  return [...new Set(changedFiles.map((file) => file.split('/')[0]))];
}

function shouldBuildAll(changedFiles: string[]): boolean {
  const baseDepsIdentifiers = ['.circleci', 'pom.xml', '.gitignore', '.prettierrc', 'gravitee-apim-e2e'];
  return changedFiles.some((file) => baseDepsIdentifiers.some((identifier) => file.includes(identifier)));
}

function shouldBuildAllFront(changedFiles: string[]): boolean {
  const frontDepsIdentifiers = ['package.json', 'nx.json', 'yarn.lock'];
  return shouldBuildAll(changedFiles) || changedFiles.some((file) => frontDepsIdentifiers.some((identifier) => file.includes(identifier)));
}

function shouldBuildHelm(changedFiles: string[]): boolean {
  const helmDepsIdentifiers = ['helm'];
  return shouldBuildAll(changedFiles) || changedFiles.some((file) => helmDepsIdentifiers.some((identifier) => file.includes(identifier)));
}

function shouldBuildWebuiLibs(changedFiles: string[]): boolean {
  return shouldBuildAllFront(changedFiles) || changedFiles.some((file) => file.includes('gravitee-apim-webui-libs'));
}

function shouldBuildConsole(changedFiles: string[]): boolean {
  return (
    shouldBuildAllFront(changedFiles) ||
    changedFiles.some((file) => file.includes(config.components.console.workdir)) ||
    changedFiles.some((file) => file.includes('gravitee-apim-webui-libs'))
  );
}

function shouldBuildPortalNext(changedFiles: string[]): boolean {
  return (
    shouldBuildAllFront(changedFiles) ||
    changedFiles.some((file) => file.includes(config.components.portal.next.project)) ||
    changedFiles.some((file) => file.includes('gravitee-apim-webui-libs'))
  );
}

function shouldBuildPortal(changedFiles: string[]): boolean {
  return (
    shouldBuildAllFront(changedFiles) ||
    changedFiles.some((file) => file.includes(config.components.portal.workdir) && !file.includes(config.components.portal.next.project))
  );
}

function shouldBuildGammaUI(changedFiles: string[]): boolean {
  return shouldBuildAllFront(changedFiles) || changedFiles.some((file) => file.includes(config.components.gamma.rootDir));
}

function shouldBuildBackend(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = [
    'pom.xml',
    'gravitee-apim-bom',
    'gravitee-apim-common',
    'gravitee-apim-definition',
    'gravitee-apim-distribution',
    'gravitee-apim-gateway',
    'gravitee-apim-integration-tests',
    'gravitee-apim-parent',
    'gravitee-apim-plugin',
    'gravitee-apim-reporter',
    'gravitee-apim-repository',
    'gravitee-apim-rest-api',
    'gravitee-gamma',
  ];
  return (
    shouldBuildAll(changedFiles) || changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

function shouldTestAllBackend(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = [
    'pom.xml',
    'gravitee-apim-bom',
    'gravitee-apim-common',
    'gravitee-apim-definition',
    'gravitee-apim-parent',
    'gravitee-apim-repository',
  ];
  return (
    shouldBuildAll(changedFiles) || changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

function shouldTestDefinition(changedFiles: string[]): boolean {
  return shouldTestAllBackend(changedFiles) || changedFiles.some((file) => file.includes('gravitee-apim-definition'));
}

function shouldTestIntegrationTests(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = [
    'gravitee-apim-bom',
    'gravitee-apim-common',
    'gravitee-apim-definition',
    'gravitee-apim-gateway',
    'gravitee-apim-integration-tests',
    'gravitee-apim-parent',
    'gravitee-apim-plugin',
    'gravitee-apim-reporter',
  ];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

function shouldTestGateway(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-repository', 'gravitee-apim-gateway'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

function shouldTestReporter(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-reporter'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

function shouldTestRepository(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-repository'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

function shouldTestPlugin(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-plugin'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}

function shouldTestRestApi(changedFiles: string[]): boolean {
  const mavenProjectsIdentifiers = ['gravitee-apim-definition', 'gravitee-apim-repository', 'gravitee-apim-rest-api'];
  return (
    shouldTestAllBackend(changedFiles) ||
    changedFiles.some((file) => mavenProjectsIdentifiers.some((identifier) => file.includes(identifier)))
  );
}
