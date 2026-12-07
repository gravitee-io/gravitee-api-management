import { parseArgv } from 'zx';

/**
 * Asks a yes/no question, and stops the command on anything but yes.
 *
 * Testing for 'n' instead lets the empty answer through — the one a stray Enter produces — and these
 * prompts guard a publication. Exiting is the caller's only outcome: a refusal must not fall through
 * to the next line.
 * @param {string} prompt asked as-is, with the (y/n) appended
 * @param {string} [refusal] printed when the answer is not yes
 */
export async function confirm(prompt, refusal = '🚦 Nothing was triggered.') {
  const answer = await question(chalk.blue(`${prompt} (y/n)\n`));
  if (!['y', 'yes'].includes(answer.trim().toLowerCase())) {
    console.log(chalk.yellow(refusal));
    process.exit(1);
  }
}

/**
 * States, in the same terms everywhere, whether this run publishes.
 *
 * The absence of a marker used to be the only sign that a run was real, which is the weakest signal
 * there is: nothing to notice, and nothing to read twice.
 * @param {boolean} dryRun
 */
export function announceMode(dryRun) {
  if (dryRun) {
    console.log(chalk.yellow(`🧪 DRY RUN — the pipeline runs with its pushes disarmed. Nothing is published.\n`));
  } else {
    console.log(chalk.red(`⚠️  REAL RELEASE — this publishes. Pass --dry-run to rehearse instead.\n`));
  }
}

const DRY_RUN = 'dry-run';
const WITH_DISTRIBUTION = 'with-distribution';
const PRE_RELEASE = 'pre-release';
const ALLOW_OUTDATED_CORE = 'allow-outdated-core';

/** Same flag to a hurried hand, a different key to minimist. */
const looksLikeDryRun = (flag) => ['dryrun', 'dry'].includes(flag.toLowerCase().replace(/[-_]/g, ''));

/**
 * Whether this run is a rehearsal.
 *
 * The default is a real release, deliberately: a release that quietly publishes nothing is as bad a
 * trap as one that publishes by surprise. What is closed here is the typo — a misspelled flag lands
 * under its own key, leaving this to answer `false`, which is the answer that publishes. Refused
 * rather than ignored, so a slip cannot look like a deliberate omission.
 * @returns {boolean}
 */
export function isDryRun() {
  const misspelled = Object.keys(argv).filter((flag) => flag !== DRY_RUN && looksLikeDryRun(flag));
  if (misspelled.length > 0) {
    console.log(chalk.red(`Unknown option --${misspelled[0]}.`));
    console.log(`Did you mean --${DRY_RUN}? Refusing rather than reading it as a real release.`);
    process.exit(1);
  }

  return !!argv[DRY_RUN];
}

/**
 * Whether the distribution release follows the core one, once the core is published and pinned.
 * @returns {boolean}
 */
export function isWithDistribution() {
  return !!argv[WITH_DISTRIBUTION];
}

/**
 * Whether the distribution is released although the core it pins misses fixes the branch carries.
 * @returns {boolean}
 */
export function isOutdatedCoreAllowed() {
  return !!argv[ALLOW_OUTDATED_CORE];
}

const HOTFIX_QUALIFIER = /-hotfix\.\d+$/;

/**
 * Whether a version is released from a branch cut off a tag rather than from its support line.
 * @param {string} version
 * @returns {boolean}
 */
export function isHotfixVersion(version) {
  return HOTFIX_QUALIFIER.test(version);
}

/**
 * Stops the release when a pre-release is not what was asked for, and the other way round.
 *
 * The version comes from the poms, so a qualifier left there after the last alpha would publish an
 * alpha where a final release was meant, and only the printed version would say so. A hotfix carries
 * a qualifier too, but it is released from its own branch, which already says what it is.
 * @param {string} version the version about to be released
 */
export function assertPreReleaseIsIntended(version) {
  const preRelease = version.includes('-') && !isHotfixVersion(version);
  if (preRelease && !argv[PRE_RELEASE]) {
    console.log(chalk.red(`${version} is a pre-release. Pass --${PRE_RELEASE} to release it.`));
    console.log(`For a final release, clear <sha1> in the pom first.`);
    process.exit(1);
  }
  if (!preRelease && argv[PRE_RELEASE]) {
    console.log(chalk.red(`--${PRE_RELEASE} was given, but ${version} is not a pre-release.`));
    console.log(`Set the qualifier in <sha1> first, or release it without the flag.`);
    process.exit(1);
  }
}

/**
 * Stops a hotfix while hotfixes are suspended.
 *
 * NextGen only takes final versions, and a hotfix ships the distribution alone, so a fix in the
 * core would not reach anyone (BX-394). A patch released from the support line does both. Lifting
 * the suspension is removing this check from its three callers.
 * @param {string} version the version being released — or, when preparing, the released version the
 * hotfix branch would be cut from
 * @param {{preparing?: boolean}} [options]
 */
export function assertHotfixesAllowed(version, { preparing = false } = {}) {
  if (!preparing && !isHotfixVersion(version)) {
    return;
  }
  const [major, minor] = version.split('.');
  console.log(chalk.red(`Hotfixes are suspended until https://gravitee.atlassian.net/browse/BX-394.`));
  console.log(`Release a patch from the support line instead: yarn prepare_core_and_distribution_release ${major}.${minor}`);
  process.exit(1);
}

const LINE = /^\d+\.\d+$/;
const VERSION = /^\d+\.\d+\.\d+(-.+)?$/;

/**
 * Reads the command line again, as strings, and makes the result the `argv` every helper reads.
 *
 * zx hands scripts what minimist made of it, which turns anything that looks like a number into one
 * — the line 4.10 arrives as 4.1 — and lets a flag swallow the word after it, so `--dry-run 4.14`
 * would lose the line. Only the arguments after the script are read: the ones before it are zx's.
 * @returns {object} the arguments, as `argv` now holds them
 */
export function parseArguments() {
  const script = process.argv.findIndex((arg) => arg.endsWith('.mjs'));
  globalThis.argv = parseArgv(process.argv.slice(script + 1), {
    string: ['_'],
    boolean: [DRY_RUN, WITH_DISTRIBUTION, PRE_RELEASE, ALLOW_OUTDATED_CORE],
  });
  return globalThis.argv;
}

/**
 * The branch a line is released from: `4.14` and `4.14.x` both name `4.14.x`, and any other branch
 * — `hotfix/4.13.0` — is taken as it is.
 *
 * A version is refused rather than read as a branch: the poms of the branch decide which version is
 * released, and a version typed here would only be refused later as a branch that does not exist.
 * @param {string} line what was typed on the command line
 * @returns {string}
 */
export function branchOfLine(line) {
  if (VERSION.test(line)) {
    const [major, minor] = line.split('.');
    console.log(chalk.red(`${line} is a version. The poms of the branch decide which one is released: name the line, ${major}.${minor}.`));
    process.exit(1);
  }
  return LINE.test(line) ? `${line}.x` : line;
}

/**
 * The branch to release, named as the only argument of the command.
 *
 * `--version` and `--branch` are refused rather than ignored: they are what the command used to
 * take, and ignoring them would release something other than what the hand that typed them meant.
 * @returns {string}
 */
export function getReleaseBranch() {
  const legacy = ['version', 'branch'].filter((flag) => flag in argv);
  if (legacy.length > 0) {
    console.log(chalk.red(`--${legacy[0]} is no longer an option.`));
    console.log(`Name the line to release, or the branch for a hotfix: 4.14, or hotfix/4.13.0. The version is read from its poms.`);
    process.exit(1);
  }
  if (argv._.length !== 1) {
    console.log(chalk.red(`Name the line to release, and only one: 4.14, or hotfix/4.13.0 for a hotfix.`));
    process.exit(1);
  }
  const branch = branchOfLine(String(argv._[0]));
  if (branch !== AIHUB_BRANCH) {
    console.log(chalk.red(`These release scripts are the ${AIHUB_BRANCH} branch's: they release ${AIHUB_BRANCH} and nothing else.`));
    console.log(`Release ${branch} from a checkout of ${branch} itself.`);
    process.exit(1);
  }
  return branch;
}

/**
 * The branch the 4.15 pre-releases of AI Hub ship from. Its release scripts release it alone, so the
 * pre-releases start from here and every other line from its own branch.
 */
const AIHUB_BRANCH = 'aihub';
