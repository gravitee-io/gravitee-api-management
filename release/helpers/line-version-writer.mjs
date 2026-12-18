import { execFileSync } from 'node:child_process';
import { $, fs, os, path } from 'zx';
import { confirm } from './option-helper.mjs';

const FILES = {
  root: 'pom.xml',
  distribution: 'gravitee-apim-distribution/pom.xml',
  chart: 'helm/Chart.yaml',
  portal: 'gravitee-apim-rest-api/gravitee-apim-rest-api-portal/gravitee-apim-rest-api-portal-rest/src/main/resources/portal-openapi.yaml',
};

/**
 * Rewrites the version of a support line in a commit of its own, and pushes it to the branch.
 *
 * Committed and pushed from this machine on purpose, rather than by CI or through a pull request:
 * the support branches are protected, so only the people allowed to bypass that protection can move
 * a line in or out of a pre-release.
 *
 * The work happens in a temporary worktree of the branch as GitHub has it, so the checkout this runs
 * from — its branch, its uncommitted changes — plays no part, as for the release commands.
 * @param {string} branch the support branch, e.g. 4.15.x
 * @param {object} options
 * @param {(files: object) => {files: object, core: object|null, distribution: object|null, pin: object|null}} options.transform
 * @param {(change: object) => string} options.nextStep what to run once pushed
 * @param {boolean} options.dryRun commit, show, but push nothing
 */
export async function rewriteLineVersion(branch, { transform, nextStep, dryRun }) {
  if (!/^\d+\.\d+\.x$/.test(branch)) {
    console.log(chalk.red(`${branch} is not a support line. Name one: 4.15, or 4.15.x.`));
    process.exit(1);
  }

  const root = (await $`git rev-parse --show-toplevel`.quiet()).stdout.trim();
  await $`git -C ${root} fetch --quiet origin ${branch}`.quiet().catch(() => {
    console.log(chalk.red(`'${branch}' does not exist on origin.`));
    process.exit(1);
  });

  const worktree = fs.mkdtempSync(path.join(os.tmpdir(), `apim-${branch}-`));
  await $`git -C ${root} worktree add --quiet --detach ${worktree} origin/${branch}`;
  // On exit rather than in a finally: every refusal below, the confirmation's included, ends the
  // process, which skips a finally.
  process.on('exit', () => execFileSync('git', ['-C', root, 'worktree', 'remove', '--force', worktree]));
  const read = (file) => fs.readFileSync(path.join(worktree, file), 'utf8');
  if (!/<revision>/.test(read(FILES.distribution))) {
    console.log(chalk.red(`${branch} was cut before the reactor split: its distribution has no version of its own.`));
    process.exit(1);
  }

  let change;
  try {
    change = transform(Object.fromEntries(Object.entries(FILES).map(([key, file]) => [key, read(file)])));
  } catch (error) {
    console.log(chalk.red(error.message));
    process.exit(1);
  }

  for (const [key, file] of Object.entries(FILES)) {
    fs.writeFileSync(path.join(worktree, file), change.files[key]);
  }

  const target = [change.core?.to, change.distribution?.to].filter((version, i, all) => version && all.indexOf(version) === i);
  await $`git -C ${worktree} commit --quiet --all -m ${`chore: prepare the ${target.join(' and ')} release [skip ci]`}`;

  console.log(chalk.blue(`\nOn ${branch}:`));
  for (const [label, moved] of [
    ['core', change.core],
    ['distribution', change.distribution],
    ['pinned core', change.pin],
  ]) {
    console.log(moved ? `  ${label.padEnd(13)} ${moved.from} → ${moved.to}` : chalk.gray(`  ${label.padEnd(13)} unchanged`));
  }
  console.log('');
  await $`git -C ${worktree} --no-pager show --format=%s%n --color=always`.pipe(process.stdout);

  if (dryRun) {
    console.log(chalk.yellow(`\n🧪 DRY RUN — nothing was pushed.`));
    return;
  }
  await confirm(`\nPush this commit to ${branch}?`, '🚦 Nothing was pushed.');
  // HEAD:refs/heads/…, never a local branch: nothing is left behind, and a branch that moved in the
  // meantime refuses the push rather than being overwritten.
  await $`git -C ${worktree} push origin HEAD:refs/heads/${branch}`;
  console.log(chalk.green(`\n${branch} is ready. Next: ${nextStep(change)}`));
}

/**
 * The release command that publishes what was just prepared: the combined one when both poms moved,
 * the lane of the one that did otherwise.
 * @param {string} line e.g. 4.15
 * @param {{core: object|null, distribution: object|null}} change
 * @param {string} [flag] appended to the command
 */
export function releaseCommand(line, { core, distribution }, flag = '') {
  const command =
    core && distribution ? 'prepare_core_and_distribution_release' : core ? 'prepare_core_release' : 'prepare_distribution_release';
  return `yarn ${command} ${line}${flag ? ` ${flag}` : ''}`;
}
