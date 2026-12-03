#!/usr/bin/env zx

import { checkToken, triggerPipeline } from '../helpers/circleci-helper.mjs';
import { releaseBothReactorsAtOnce } from '../helpers/full-release-helper.mjs';
import {
  assertChartMatchesVersion,
  assertCoreTagIsFree,
  assertTagIsFree,
  DISTRIBUTION_POM,
  hasOwnDistributionVersion,
  readReleaseVersion,
  ROOT_POM,
} from '../helpers/version-helper.mjs';
import {
  announceMode,
  assertHotfixesAllowed,
  assertPreReleaseIsIntended,
  confirm,
  getReleaseBranch,
  isDryRun,
  isWithDistribution,
  parseArguments,
} from '../helpers/option-helper.mjs';

parseArguments();
const targetBranch = getReleaseBranch();
const dryRun = isDryRun();
const withDistribution = isWithDistribution();

await checkToken();

if (!(await hasOwnDistributionVersion(targetBranch))) {
  if (!withDistribution) {
    const line = targetBranch.replace(/\.x$/, '');
    console.log(chalk.red(`${targetBranch} predates the reactor split: its core only releases with its distribution.`));
    console.log(`yarn prepare_core_and_distribution_release ${line}`);
    process.exit(1);
  }
  await releaseBothReactorsAtOnce(targetBranch, dryRun);
  process.exit(0);
}

const releasingVersion = await readReleaseVersion(targetBranch, ROOT_POM);
assertHotfixesAllowed(releasingVersion);
assertPreReleaseIsIntended(releasingVersion);

// Read-only, and run here rather than in CI: it refuses in a second instead of after a pipeline has
// spun up, and before anything has been written.
await assertCoreTagIsFree(releasingVersion);

// The distribution is tagged by CI once the core is published and pinned, so it is checked here, the
// last moment anyone is watching. Its pin is not: CI advances it onto this core first.
const distributionVersion = withDistribution ? await readReleaseVersion(targetBranch, DISTRIBUTION_POM) : undefined;
if (distributionVersion) {
  assertPreReleaseIsIntended(distributionVersion);
  await assertChartMatchesVersion(distributionVersion, targetBranch);
  await assertTagIsFree(distributionVersion);
}

console.log(chalk.green(`💪 Preparing the core release of ${releasingVersion}\n`));
announceMode(dryRun);
console.log(chalk.blue(`Branch: ${targetBranch}`));
console.log(chalk.blue(`Tag: core_${releasingVersion}\n`));
console.log(`CI will commit ${releasingVersion}, tag it, and reopen ${targetBranch} on the next version.`);
console.log(`Pushing that tag is what publishes the core — the branch is pushed first.\n`);
if (distributionVersion) {
  console.log(chalk.blue(`Then the distribution: ${distributionVersion}, tag ${distributionVersion}\n`));
  console.log(`Once the core is published and pinned, CI commits ${distributionVersion}, tags it, and reopens ${targetBranch} again.`);
  if (dryRun) {
    console.log(chalk.yellow(`A dry run pushes no tag, so it stops at the core: the distribution follows a pushed tag only.`));
  }
  console.log();
}

await confirm(`Should we continue?`);

await triggerPipeline(targetBranch, {
  gio_action: 'prepare_core_release',
  dry_run: dryRun,
  graviteeio_version: releasingVersion,
  with_distribution: withDistribution,
});
