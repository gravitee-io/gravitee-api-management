import assert from 'node:assert/strict';
import { afterEach, describe, it } from 'node:test';
import {
  assertHotfixesAllowed,
  assertPreReleaseIsIntended,
  branchOfLine,
  confirm,
  getPreReleaseKind,
  getReleaseBranch,
  isDryRun,
  isWithDistribution,
  parseArguments,
} from './option-helper.mjs';

describe('confirm', () => {
  const realQuestion = globalThis.question;
  const realChalk = globalThis.chalk;
  const realLog = console.log;
  const realExit = process.exit;

  /** Stubs what zx provides as globals, so the helper can run under plain `node --test`. */
  function stub(answer) {
    const printed = [];
    globalThis.question = async () => answer;
    globalThis.chalk = { blue: (s) => s, yellow: (s) => s, red: (s) => s };
    console.log = (line) => printed.push(line);
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
    return printed;
  }

  afterEach(() => {
    globalThis.question = realQuestion;
    globalThis.chalk = realChalk;
    console.log = realLog;
    process.exit = realExit;
  });

  for (const answer of ['y', 'Y', 'yes', 'YES', ' y ', 'y\n']) {
    it(`continues on ${JSON.stringify(answer)}`, async () => {
      stub(answer);

      await confirm('Should we continue?');
    });
  }

  // The empty answer is the one a stray Enter produces, and the old prompts tested for 'n', which
  // let it through. Every one of these used to mean "go ahead".
  for (const answer of ['', ' ', '\n', 'n', 'N', 'no', 'nope', 'maybe', 'yeah']) {
    it(`stops on ${JSON.stringify(answer)}`, async () => {
      stub(answer);

      await assert.rejects(() => confirm('Should we continue?'), { message: 'exit 1' });
    });
  }

  it('prints the refusal it was given', async () => {
    const printed = stub('n');

    await assert.rejects(() => confirm('Should we continue?', 'Nothing was triggered.'), { message: 'exit 1' });

    assert.deepEqual(printed, ['Nothing was triggered.']);
  });

  it('says nothing when the answer is yes', async () => {
    const printed = stub('y');

    await confirm('Should we continue?');

    assert.deepEqual(printed, []);
  });
});

describe('isDryRun', () => {
  const realArgv = globalThis.argv;
  const realChalk = globalThis.chalk;
  const realLog = console.log;
  const realExit = process.exit;

  function stub(args) {
    globalThis.argv = { _: [], ...args };
    globalThis.chalk = { red: (s) => s };
    console.log = () => {};
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
  }

  afterEach(() => {
    globalThis.argv = realArgv;
    globalThis.chalk = realChalk;
    console.log = realLog;
    process.exit = realExit;
  });

  it('is a rehearsal when the flag is there', () => {
    stub({ 'dry-run': true });

    assert.equal(isDryRun(), true);
  });

  it('is a real release when no flag is given', () => {
    stub({ version: '4.13.0' });

    assert.equal(isDryRun(), false);
  });

  // Errs on the safe side, and worth knowing: the value is not read, only the flag's presence.
  it('is still a rehearsal when the flag carries a value', () => {
    stub({ 'dry-run': 'false' });

    assert.equal(isDryRun(), true);
  });

  for (const flag of ['dryrun', 'dry_run', 'dryRun', 'DRY-RUN', 'Dry_Run', 'dry']) {
    it(`refuses --${flag} rather than reading it as a real release`, () => {
      stub({ [flag]: true, version: '4.13.0' });

      assert.throws(() => isDryRun(), { message: 'exit 1' });
    });
  }

  it('leaves unrelated options alone', () => {
    stub({ version: '4.13.0', branch: 'master', latest: true });

    assert.equal(isDryRun(), false);
  });
});

describe('branchOfLine', () => {
  const realChalk = globalThis.chalk;
  const realLog = console.log;
  const realExit = process.exit;

  function stub() {
    const printed = [];
    globalThis.chalk = { red: (s) => s };
    console.log = (line) => printed.push(line);
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
    return printed;
  }

  afterEach(() => {
    globalThis.chalk = realChalk;
    console.log = realLog;
    process.exit = realExit;
  });

  it('reads a line as its support branch', () => {
    assert.equal(branchOfLine('4.14'), '4.14.x');
  });

  it('takes the support branch itself as it is', () => {
    assert.equal(branchOfLine('4.14.x'), '4.14.x');
  });

  it('takes a hotfix branch as it is', () => {
    assert.equal(branchOfLine('hotfix/4.13.0'), 'hotfix/4.13.0');
  });

  // The habit the command used to require. Read as a branch, it would be refused later as a branch
  // that does not exist, which says nothing about what to type instead.
  for (const version of ['4.14.6', '4.15.0-alpha.1', '4.13.0-hotfix.1']) {
    it(`refuses the version ${version}, which the poms decide`, () => {
      const printed = stub();

      assert.throws(() => branchOfLine(version), { message: 'exit 1' });
      assert.ok(
        printed.some((line) => line.includes('4.1')),
        printed.join('\n'),
      );
    });
  }
});

describe('getReleaseBranch', () => {
  const realArgv = globalThis.argv;
  const realChalk = globalThis.chalk;
  const realLog = console.log;
  const realExit = process.exit;

  function stub(args) {
    globalThis.argv = { _: [], ...args };
    globalThis.chalk = { red: (s) => s };
    console.log = () => {};
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
  }

  afterEach(() => {
    globalThis.argv = realArgv;
    globalThis.chalk = realChalk;
    console.log = realLog;
    process.exit = realExit;
  });

  it('releases the branch of the line named on the command line', () => {
    stub({ _: ['4.14'] });

    assert.equal(getReleaseBranch(), '4.14.x');
  });

  it('refuses to guess when no line is named', () => {
    stub({});

    assert.throws(() => getReleaseBranch(), { message: 'exit 1' });
  });

  it('refuses two lines at once', () => {
    stub({ _: ['4.13', '4.14'] });

    assert.throws(() => getReleaseBranch(), { message: 'exit 1' });
  });

  for (const flag of ['version', 'branch']) {
    it(`refuses --${flag}, which no longer exists, rather than ignoring it`, () => {
      stub({ _: ['4.14'], [flag]: '4.14.6' });

      assert.throws(() => getReleaseBranch(), { message: 'exit 1' });
    });
  }
});

describe('parseArguments', () => {
  const realArgv = process.argv;

  afterEach(() => {
    process.argv = realArgv;
  });

  // minimist turns anything that looks like a number into one, and 4.10 is the number 4.1.
  it('keeps a line as it was typed', () => {
    process.argv = ['node', 'cli.js', '--quiet', 'steps/prepare_core_release.mjs', '4.10'];

    assert.deepEqual(parseArguments()._, ['4.10']);
  });

  it('does not let --dry-run swallow the line that follows it', () => {
    process.argv = ['node', 'cli.js', 'steps/prepare_core_release.mjs', '--dry-run', '4.14'];

    const parsed = parseArguments();

    assert.deepEqual(parsed._, ['4.14']);
    assert.equal(parsed['dry-run'], true);
  });

  it('does not let --pre-release swallow the line that follows it', () => {
    process.argv = ['node', 'cli.js', 'steps/prepare_core_release.mjs', '--pre-release', '4.15'];

    assert.deepEqual(parseArguments()._, ['4.15']);
  });

  it('does not let --with-distribution swallow the line that follows it', () => {
    process.argv = ['node', 'cli.js', 'steps/prepare_core_release.mjs', '--with-distribution', '4.14'];

    const parsed = parseArguments();

    assert.deepEqual(parsed._, ['4.14']);
    assert.equal(parsed['with-distribution'], true);
  });

  it('does not let --beta or --rc swallow the line that follows it', () => {
    process.argv = ['node', 'cli.js', 'steps/prepare_pre_release.mjs', '--beta', '4.15', '--rc'];

    const parsed = parseArguments();

    assert.deepEqual(parsed._, ['4.15']);
    assert.equal(parsed.beta, true);
    assert.equal(parsed.rc, true);
  });

  it('leaves out the arguments meant for zx itself', () => {
    process.argv = ['node', 'cli.js', '--quiet', 'steps/prepare_core_release.mjs', '4.14'];

    assert.equal(parseArguments().quiet, undefined);
  });
});

describe('isWithDistribution', () => {
  const realArgv = globalThis.argv;

  afterEach(() => {
    globalThis.argv = realArgv;
  });

  it('releases the distribution after the core when asked', () => {
    globalThis.argv = { _: ['4.14'], 'with-distribution': true };

    assert.equal(isWithDistribution(), true);
  });

  it('releases the core alone by default', () => {
    globalThis.argv = { _: ['4.14'] };

    assert.equal(isWithDistribution(), false);
  });
});

describe('getPreReleaseKind', () => {
  const realArgv = globalThis.argv;
  const realChalk = globalThis.chalk;
  const realLog = console.log;
  const realExit = process.exit;

  function stub(args) {
    globalThis.argv = { _: ['4.15'], ...args };
    globalThis.chalk = { red: (s) => s };
    console.log = () => {};
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
  }

  afterEach(() => {
    globalThis.argv = realArgv;
    globalThis.chalk = realChalk;
    console.log = realLog;
    process.exit = realExit;
  });

  it('is an alpha by default', () => {
    stub({});

    assert.equal(getPreReleaseKind(), 'alpha');
  });

  it('is a beta or an RC when asked', () => {
    stub({ beta: true });
    assert.equal(getPreReleaseKind(), 'beta');

    stub({ rc: true });
    assert.equal(getPreReleaseKind(), 'rc');
  });

  it('refuses two kinds at once', () => {
    stub({ beta: true, rc: true });

    assert.throws(() => getPreReleaseKind(), /exit 1/);
  });
});

describe('assertPreReleaseIsIntended', () => {
  const realArgv = globalThis.argv;
  const realChalk = globalThis.chalk;
  const realLog = console.log;
  const realExit = process.exit;

  function stub(args) {
    globalThis.argv = { _: ['4.14'], ...args };
    globalThis.chalk = { red: (s) => s };
    console.log = () => {};
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
  }

  afterEach(() => {
    globalThis.argv = realArgv;
    globalThis.chalk = realChalk;
    console.log = realLog;
    process.exit = realExit;
  });

  it('lets a final release through', () => {
    stub({});

    assertPreReleaseIsIntended('4.14.6');
  });

  // The qualifier left in the pom after the last alpha: the release it would publish is not the
  // final one the hand that typed the command expects.
  for (const version of ['4.15.0-alpha.3', '4.15.0-beta.1', '4.15.0-rc.2', '4.15.0-m.1']) {
    it(`refuses ${version} unless --pre-release says it is meant`, () => {
      stub({});

      assert.throws(() => assertPreReleaseIsIntended(version), { message: 'exit 1' });
    });

    it(`releases ${version} with --pre-release`, () => {
      stub({ 'pre-release': true });

      assertPreReleaseIsIntended(version);
    });
  }

  it('refuses --pre-release on a final version, which would not be what was asked either', () => {
    stub({ 'pre-release': true });

    assert.throws(() => assertPreReleaseIsIntended('4.14.6'), { message: 'exit 1' });
  });

  // A hotfix carries a qualifier too, but its branch already says what it is.
  it('lets a hotfix through without the flag', () => {
    stub({});

    assertPreReleaseIsIntended('4.13.0-hotfix.1');
  });
});

describe('assertHotfixesAllowed', () => {
  const realChalk = globalThis.chalk;
  const realLog = console.log;
  const realExit = process.exit;

  function stub() {
    const printed = [];
    globalThis.chalk = { red: (s) => s };
    console.log = (line) => printed.push(line);
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
    return printed;
  }

  afterEach(() => {
    globalThis.chalk = realChalk;
    console.log = realLog;
    process.exit = realExit;
  });

  it('refuses a hotfix while they are suspended, and says what to release instead', () => {
    const printed = stub();

    assert.throws(() => assertHotfixesAllowed('4.13.7-hotfix.1'), { message: 'exit 1' });
    assert.ok(
      printed.some((line) => line.includes('prepare_core_and_distribution_release 4.13')),
      printed.join('\n'),
    );
  });

  it('refuses the preparation of a hotfix branch, which names a released version', () => {
    stub();

    assert.throws(() => assertHotfixesAllowed('4.13.7', { preparing: true }), { message: 'exit 1' });
  });

  for (const version of ['4.13.8', '4.15.0-alpha.1']) {
    it(`lets ${version} through`, () => {
      stub();

      assertHotfixesAllowed(version);
    });
  }
});
