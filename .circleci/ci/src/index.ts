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
import {
  bumpedDistributionVersions,
  chainsDistributionRelease,
  changedFiles,
  changedVersionProperties,
  changesOnlyVersionProperties,
  coreVersionFromTag,
  diffRef,
  distributionVersionFromTag,
  isBlank,
  isLatestRelease,
  isSupportBranch,
  isSupportBranchOrMaster,
  remoteSupportBranches,
  remoteTags,
  tagMessage,
} from './utils';
import { argv } from 'node:process';
import { buildCIPipeline, CircleCIEnvironment } from './pipelines';
import * as fs from 'fs';

const destFile = argv.slice(2).at(0) ?? './dynamicConfig.yml';

const CIRCLE_BRANCH: string | undefined = process.env.CIRCLE_BRANCH ?? '';
const CIRCLE_BUILD_NUM: string = process.env.CIRCLE_BUILD_NUM ?? '';
const CIRCLE_SHA1: string = process.env.CIRCLE_SHA1 ?? '';
const CI_ACTION: string | undefined = process.env.CI_ACTION;
const CI_DRY_RUN: string | undefined = process.env.CI_DRY_RUN;
const CI_GRAVITEEIO_VERSION: string = process.env.CI_GRAVITEEIO_VERSION ?? '';
const CI_WITH_DISTRIBUTION: string | undefined = process.env.CI_WITH_DISTRIBUTION;
const CI_ALLOW_OUTDATED_CORE: string | undefined = process.env.CI_ALLOW_OUTDATED_CORE;
const GIT_BASE_BRANCH: string = process.env.GIT_BASE_BRANCH ?? 'master';
const GIT_COMMON_COMMIT_HASH: string = process.env.GIT_COMMON_COMMIT_HASH ?? '';
const APIM_VERSION_PATH: string | undefined = process.env.APIM_VERSION_PATH;
const CIRCLE_TAG: string = process.env.CIRCLE_TAG ?? '';

if (isBlank(CIRCLE_SHA1)) {
  console.error('No CIRCLE_SHA1 defined');
  process.exit(1);
}

/**
 * A core release tag carries everything the lane needs: which pipeline to build, and the version to
 * publish. Nothing is passed as a pipeline parameter on that path, so the artefacts come from the
 * tagged tree rather than from a branch head that has moved on since.
 */
const coreReleaseVersion = coreVersionFromTag(CIRCLE_TAG);

/**
 * The distribution releases under the bare version. Same principle as above: the tag carries the
 * version, so nothing is passed as a pipeline parameter and the artefacts come from the tagged tree.
 */
const distributionReleaseVersion = distributionVersionFromTag(CIRCLE_TAG);

const releasedByTag = coreReleaseVersion ?? distributionReleaseVersion;

/** Which lane the pipeline is generating for. A tag decides it; off a tag, the parameter does. */
const action =
  coreReleaseVersion !== undefined
    ? 'core_release'
    : distributionReleaseVersion !== undefined
      ? 'distribution_release'
      : (CI_ACTION ?? 'pull_requests');

// A pipeline started by a tag receives no parameter: whether the distribution follows is in the tag.
const releaseDistributionAfter =
  coreReleaseVersion === undefined ? Promise.resolve(false) : tagMessage(CIRCLE_TAG).then(chainsDistributionRelease);

/**
 * Which images take the `latest` tag. It used to be a pipeline parameter, answered from memory; a
 * tag-triggered pipeline receives none, so it is read from what has already been released instead.
 *
 * Only this lane ever asks. The `latest` tag is pushed on the release path alone — every other
 * workflow builds images with `isProd` false — so anything that is not a distribution tag answers
 * no without looking.
 */
const dockerTagAsLatest =
  distributionReleaseVersion === undefined
    ? Promise.resolve(false)
    : remoteTags().then((tags) => isLatestRelease(distributionReleaseVersion, tags));

/**
 * Which versions have been released, and which support branches exist, for the bridge compatibility
 * matrix: it tests the server against the minors before it, and a line that has a branch but no
 * release yet contributes its branch tip alone. Left undefined everywhere else, so a workflow that
 * starts needing them says so instead of quietly reading an empty list.
 *
 * The tags are also read on a push to a support branch and on a distribution release: only the
 * newest released lines trigger the SaaS Docker images pipeline, and which ones those are is a
 * question for the remote. The branches are also read on a push to a support branch: only the newest
 * one deploys on the NextGen integration environment.
 */
const isBridgeRun = action === 'bridge_compatibility_tests';
const isSupportBranchPush = action === 'pull_requests' && isSupportBranch(CIRCLE_BRANCH);
const isDistributionRelease = action === 'distribution_release';
const releasedTags = isBridgeRun || isSupportBranchPush || isDistributionRelease ? remoteTags() : Promise.resolve(undefined);
const supportBranches = isBridgeRun || isSupportBranchPush ? remoteSupportBranches() : Promise.resolve(undefined);

/**
 * The pipeline generation is available according to different conditions:
 *     - if the branch is supported ( CIRCLE_BRANCH is master or a support branch )
 *     - if we are working on a branch with changes committed on the base branch
 */
const comparedWithBase = releasedByTag === undefined && !isSupportBranchOrMaster(CIRCLE_BRANCH);
const changed = comparedWithBase ? changedFiles(diffRef(GIT_COMMON_COMMIT_HASH, GIT_BASE_BRANCH)) : Promise.resolve([]);
const versionProperties = comparedWithBase
  ? changedVersionProperties(diffRef(GIT_COMMON_COMMIT_HASH, GIT_BASE_BRANCH))
  : Promise.resolve([]);
const onlyVersionProperties = comparedWithBase
  ? changesOnlyVersionProperties(diffRef(GIT_COMMON_COMMIT_HASH, GIT_BASE_BRANCH))
  : Promise.resolve(false);
const distributionVersions = comparedWithBase
  ? bumpedDistributionVersions(diffRef(GIT_COMMON_COMMIT_HASH, GIT_BASE_BRANCH))
  : Promise.resolve([]);

Promise.all([
  changed,
  versionProperties,
  onlyVersionProperties,
  distributionVersions,
  dockerTagAsLatest,
  releasedTags,
  supportBranches,
  releaseDistributionAfter,
])
  .then(
    ([changes, properties, onlyProperties, bumpedVersions, tagAsLatest, tags, branches, distributionAfter]) =>
      ({
        baseBranch: GIT_BASE_BRANCH,
        branch: CIRCLE_BRANCH,
        buildNum: CIRCLE_BUILD_NUM, // TODO merge this line with the next one when everything is working on the CI
        buildId: CIRCLE_BUILD_NUM,
        sha1: CIRCLE_SHA1,
        action,
        tag: CIRCLE_TAG === '' ? undefined : CIRCLE_TAG,
        // A tag is never a rehearsal. `dry_run` defaults to true and no parameter reaches this path,
        // so without this a pushed tag would publish nothing and go green. Rehearsals keep the API
        // trigger, which is where the flag belongs.
        isDryRun: releasedByTag !== undefined ? false : CI_DRY_RUN !== 'false',
        withDistribution: CI_WITH_DISTRIBUTION === 'true',
        allowOutdatedCore: CI_ALLOW_OUTDATED_CORE === 'true',
        releaseDistributionAfter: distributionAfter,
        graviteeioVersion: releasedByTag ?? CI_GRAVITEEIO_VERSION,
        changedFiles: changes,
        changedVersionProperties: properties,
        changesOnlyVersionProperties: onlyProperties,
        bumpedDistributionVersions: bumpedVersions,
        apimVersionPath: APIM_VERSION_PATH ?? '/home/circleci/project/pom.xml',
        dockerTagAsLatest: tagAsLatest,
        releasedTags: tags,
        supportBranches: branches,
      }) as CircleCIEnvironment,
  )
  .then((environment: CircleCIEnvironment) => buildCIPipeline(environment))
  .then((dynamicConfig) => {
    if (dynamicConfig !== null) {
      const yaml = dynamicConfig.stringify();

      fs.writeFile(destFile, yaml, (err) => {
        if (err) {
          console.error('💥', err);
          return;
        }
      });
    }
  })
  .catch((error) => {
    console.error(error);
    process.exit(1);
  });
