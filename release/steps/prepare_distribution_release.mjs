#!/usr/bin/env zx

import { checkToken, triggerPipeline } from '../helpers/circleci-helper.mjs';
import { releaseBothReactorsAtOnce } from '../helpers/full-release-helper.mjs';
import {
  assertChartMatchesVersion,
  assertPinIsReleasable,
  assertTagIsFree,
  DISTRIBUTION_POM,
  hasOwnDistributionVersion,
  readReleaseVersion,
} from '../helpers/version-helper.mjs';
import {
  announceMode,
  assertHotfixesAllowed,
  assertPreReleaseIsIntended,
  confirm,
  getReleaseBranch,
  isDryRun,
  isOutdatedCoreAllowed,
  parseArguments,
} from '../helpers/option-helper.mjs';

parseArguments();
const targetBranch = getReleaseBranch();
const dryRun = isDryRun();

await checkToken();

if (!(await hasOwnDistributionVersion(targetBranch))) {
  await releaseBothReactorsAtOnce(targetBranch, dryRun);
  process.exit(0);
}

// The distribution's own pom, not the root's: the core lane releases that one under its own tag, and
// the two versions do not have to agree.
const releasingVersion = await readReleaseVersion(targetBranch, DISTRIBUTION_POM);
assertHotfixesAllowed(releasingVersion);
assertPreReleaseIsIntended(releasingVersion);

// Read-only, and run here rather than in CI: they refuse in a second instead of after a pipeline
// has spun up, and they refuse before anything has been written.
await assertChartMatchesVersion(releasingVersion, targetBranch);
await assertPinIsReleasable(releasingVersion, targetBranch);
await assertTagIsFree(releasingVersion);

console.log(chalk.green(`💪 Preparing the distribution release of ${releasingVersion}\n`));
announceMode(dryRun);
console.log(chalk.blue(`Branch: ${targetBranch}`));
console.log(chalk.blue(`Tag: ${releasingVersion}\n`));
console.log(`CI will commit ${releasingVersion}, tag it, and reopen ${targetBranch} on the next version.`);
console.log(`Pushing that tag is what publishes the product — the branch is pushed first.\n`);

await confirm(`Should we continue?`);

await triggerPipeline(targetBranch, {
  gio_action: 'prepare_distribution_release',
  dry_run: dryRun,
  graviteeio_version: releasingVersion,
  // Sent only when asked: CircleCI refuses a parameter the branch does not declare.
  ...(isOutdatedCoreAllowed() && { allow_outdated_core: true }),
});
