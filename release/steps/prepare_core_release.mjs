#!/usr/bin/env zx

import { checkToken, triggerPipeline } from '../helpers/circleci-helper.mjs';
import { assertCoreTagIsFree, readReleaseVersion, ROOT_POM } from '../helpers/version-helper.mjs';
import { announceMode, confirm, getReleaseBranch, isDryRun, isHotfixVersion, parseArguments } from '../helpers/option-helper.mjs';

parseArguments();
const targetBranch = getReleaseBranch();
const dryRun = isDryRun();

await checkToken();

const releasingVersion = await readReleaseVersion(targetBranch, ROOT_POM);

// A hotfix version is released from a branch cut off a tag, and the pinning job derives its target
// from the version — so it would open the pull request on the support line, the one branch that must
// not receive this core, while the hotfix branch that needs it got nothing. Refused rather than
// guessed until BX-394 gives the hotfix lane its own shape.
if (isHotfixVersion(releasingVersion)) {
  console.log(chalk.red(`${releasingVersion} is a hotfix version, and the core lane cannot pin it yet.`));
  console.log(`See https://gravitee.atlassian.net/browse/BX-394.`);
  process.exit(1);
}

// Read-only, and run here rather than in CI: it refuses in a second instead of after a pipeline has
// spun up, and before anything has been written.
await assertCoreTagIsFree(releasingVersion);

console.log(chalk.green(`💪 Preparing the core release of ${releasingVersion}\n`));
announceMode(dryRun);
console.log(chalk.blue(`Branch: ${targetBranch}`));
console.log(chalk.blue(`Tag: core_${releasingVersion}\n`));
console.log(`CI will commit ${releasingVersion}, tag it, and reopen ${targetBranch} on the next version.`);
console.log(`Pushing that tag is what publishes the core — the branch is pushed first.\n`);

await confirm(`Should we continue?`);

await triggerPipeline(targetBranch, {
  gio_action: 'prepare_core_release',
  dry_run: dryRun,
  graviteeio_version: releasingVersion,
});
