import { triggerPipeline } from './circleci-helper.mjs';
import { announceMode, assertHotfixesAllowed, assertPreReleaseIsIntended, confirm } from './option-helper.mjs';
import { assertChartMatchesVersion, assertTagIsFree, readReleaseVersion, ROOT_POM } from './version-helper.mjs';

/**
 * Releases a line cut before the reactor split, where the core and the distribution are one reactor
 * and release together.
 *
 * The pipeline is the full_release of the branch's own CI configuration, so only the trigger lives
 * here. Its parameters are the ones 4.10.x to 4.12.x read — the same on all three.
 * @param {string} branch the branch to release
 * @param {boolean} dryRun
 */
export async function releaseBothReactorsAtOnce(branch, dryRun) {
  const version = await readReleaseVersion(branch, ROOT_POM);
  assertHotfixesAllowed(version);
  assertPreReleaseIsIntended(version);

  await assertChartMatchesVersion(version, branch);
  await assertTagIsFree(version);

  console.log(chalk.green(`💪 Preparing the full release of ${version}\n`));
  announceMode(dryRun);
  console.log(chalk.blue(`Branch: ${branch}`));
  console.log(chalk.blue(`Tag: ${version}\n`));
  console.log(`${branch} predates the reactor split: the core and the distribution release together, through its full_release.\n`);

  await confirm(`Should we continue?`);

  await triggerPipeline(branch, {
    gio_action: 'full_release',
    dry_run: dryRun,
    graviteeio_version: version,
  });
}
