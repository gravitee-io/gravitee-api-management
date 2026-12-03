import assert from 'node:assert/strict';
import { afterEach, describe, it } from 'node:test';
import {
  DISTRIBUTION_POM,
  ROOT_POM,
  assertChartMatchesVersion,
  assertPinIsReleasable,
  assertCoreTagIsFree,
  assertTagIsFree,
  hasOwnDistributionVersion,
  readReleaseVersion,
  versionFromPom,
} from './version-helper.mjs';

const pom = (properties) => `<project>
  <artifactId>gravitee-api-management</artifactId>
  <version>\${revision}\${sha1}\${changelist}</version>
  <properties>
${properties}
  </properties>
</project>`;

describe('versionFromPom', () => {
  it('reads a final release, whose qualifier element is self-closing', () => {
    const xml = pom('    <revision>4.12.18</revision>\n    <sha1 />\n    <changelist>-SNAPSHOT</changelist>');
    assert.equal(versionFromPom(xml), '4.12.18');
  });

  it('reads a final release whose qualifier element is empty', () => {
    const xml = pom('    <revision>4.12.18</revision>\n    <sha1></sha1>\n    <changelist>-SNAPSHOT</changelist>');
    assert.equal(versionFromPom(xml), '4.12.18');
  });

  it('reads a pre-release', () => {
    const xml = pom('    <revision>4.13.0</revision>\n    <sha1>-alpha.1</sha1>\n    <changelist>-SNAPSHOT</changelist>');
    assert.equal(versionFromPom(xml), '4.13.0-alpha.1');
  });

  it('reads a hotfix', () => {
    const xml = pom('    <revision>4.12.17</revision>\n    <sha1>-hotfix.2</sha1>\n    <changelist>-SNAPSHOT</changelist>');
    assert.equal(versionFromPom(xml), '4.12.17-hotfix.2');
  });

  it('ignores the changelist, which the release clears', () => {
    const released = pom('    <revision>4.12.18</revision>\n    <sha1 />\n    <changelist />');
    const snapshot = pom('    <revision>4.12.18</revision>\n    <sha1 />\n    <changelist>-SNAPSHOT</changelist>');
    assert.equal(versionFromPom(released), versionFromPom(snapshot));
  });

  it('refuses a pom that carries no revision, rather than guessing', () => {
    assert.throws(() => versionFromPom('<project><version>4.12.18</version></project>'), /revision/);
  });
});

describe('assertCoreTagIsFree', () => {
  const realFetch = globalThis.fetch;
  const realChalk = globalThis.chalk;
  const realExit = process.exit;

  /** Stubs what zx provides as globals, so the helper can run under plain `node --test`. */
  function stub(status) {
    const calls = [];
    globalThis.fetch = async (url) => {
      calls.push(url);
      return { ok: status === 200, status, statusText: `status ${status}` };
    };
    globalThis.chalk = { red: (s) => s, yellow: (s) => s };
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
    return calls;
  }

  afterEach(() => {
    globalThis.fetch = realFetch;
    globalThis.chalk = realChalk;
    process.exit = realExit;
  });

  it('passes when the tag does not exist yet', async () => {
    const calls = stub(404);

    await assertCoreTagIsFree('4.13.0');

    assert.equal(calls.length, 1);
    assert.ok(calls[0].endsWith('/git/ref/tags/core_4.13.0'), calls[0]);
  });

  it('refuses a version whose tag already exists', async () => {
    stub(200);

    await assert.rejects(() => assertCoreTagIsFree('4.13.0'), { message: 'exit 1' });
  });

  it('refuses rather than guess when GitHub does not answer', async () => {
    stub(500);

    await assert.rejects(() => assertCoreTagIsFree('4.13.0'), { message: 'exit 1' });
  });
});

describe('readReleaseVersion', () => {
  const realFetch = globalThis.fetch;
  const realChalk = globalThis.chalk;
  const realExit = process.exit;

  const pom = (revision, sha1 = '<sha1 />') => `<project><properties>
  <revision>${revision}</revision>${sha1}<changelist>-SNAPSHOT</changelist>
</properties></project>`;

  /** Serves a pom per path; anything absent from the map answers 404, as GitHub would. */
  function stub(poms, { branchExists = true } = {}) {
    const asked = [];
    globalThis.fetch = async (url) => {
      if (url.includes('/branches/')) {
        asked.push(url);
        return branchExists ? { ok: true, status: 200 } : { ok: false, status: 404, statusText: 'Not Found' };
      }
      asked.push(url);
      const path = decodeURIComponent(url.split('/contents/')[1].split('?')[0]);
      const body = poms[path];
      return body === undefined ? { ok: false, status: 404, statusText: 'Not Found' } : { ok: true, status: 200, text: async () => body };
    };
    globalThis.chalk = { red: (s) => s, yellow: (s) => s };
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
    return asked;
  }

  afterEach(() => {
    globalThis.fetch = realFetch;
    globalThis.chalk = realChalk;
    process.exit = realExit;
  });

  it('reads the version the root pom of the branch will publish', async () => {
    const asked = stub({ 'pom.xml': pom('4.14.6') });

    assert.equal(await readReleaseVersion('4.14.x', ROOT_POM), '4.14.6');
    assert.ok(asked.at(-1).endsWith('/contents/pom.xml?ref=4.14.x'), asked.at(-1));
  });

  it('reads the distribution pom on its own, the two reactors moving apart', async () => {
    stub({ 'pom.xml': pom('4.14.9'), 'gravitee-apim-distribution/pom.xml': pom('4.14.3') });

    assert.equal(await readReleaseVersion('4.14.x', DISTRIBUTION_POM), '4.14.3');
  });

  it('keeps the qualifier, which is part of what gets published', async () => {
    stub({ 'pom.xml': pom('4.15.0', '<sha1>-alpha.2</sha1>') });

    assert.equal(await readReleaseVersion('4.15.x', ROOT_POM), '4.15.0-alpha.2');
  });

  it('refuses a branch the repository does not have', async () => {
    stub({ 'pom.xml': pom('4.14.6') }, { branchExists: false });

    await assert.rejects(() => readReleaseVersion('4.99.x', ROOT_POM), { message: 'exit 1' });
  });

  it('refuses a pom the branch does not carry', async () => {
    stub({ 'pom.xml': pom('4.14.6') });

    await assert.rejects(() => readReleaseVersion('4.14.x', DISTRIBUTION_POM), { message: 'exit 1' });
  });

  it('refuses a distribution that inherits the root version, on a line cut before the reactor split', async () => {
    stub({
      'pom.xml': pom('4.12.20'),
      'gravitee-apim-distribution/pom.xml': '<project><parent><version>${revision}</version></parent></project>',
    });

    await assert.rejects(() => readReleaseVersion('4.12.x', DISTRIBUTION_POM), { message: 'exit 1' });
  });
});

describe('hasOwnDistributionVersion', () => {
  const realFetch = globalThis.fetch;
  const realChalk = globalThis.chalk;
  const realExit = process.exit;

  function stub(distributionPom, { branchExists = true } = {}) {
    globalThis.fetch = async (url) => {
      if (url.includes('/branches/')) {
        return branchExists ? { ok: true, status: 200 } : { ok: false, status: 404, statusText: 'Not Found' };
      }
      return { ok: true, status: 200, text: async () => distributionPom };
    };
    globalThis.chalk = { red: (s) => s, yellow: (s) => s };
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
  }

  afterEach(() => {
    globalThis.fetch = realFetch;
    globalThis.chalk = realChalk;
    process.exit = realExit;
  });

  it('is true on a line cut after the reactor split', async () => {
    stub('<project><properties><revision>4.14.4</revision><sha1 /></properties></project>');

    assert.equal(await hasOwnDistributionVersion('4.14.x'), true);
  });

  it('is false on a line cut before it, where the distribution inherits the root version', async () => {
    stub('<project><parent><version>${revision}${sha1}${changelist}</version></parent></project>');

    assert.equal(await hasOwnDistributionVersion('4.12.x'), false);
  });

  it('refuses a branch the repository does not have, rather than calling it an old line', async () => {
    stub('', { branchExists: false });

    await assert.rejects(() => hasOwnDistributionVersion('4.99.x'), { message: 'exit 1' });
  });
});

describe('assertChartMatchesVersion', () => {
  const realFetch = globalThis.fetch;
  const realChalk = globalThis.chalk;
  const realExit = process.exit;

  // `version:` appears again under dependencies, so only the line-anchored first one counts — the
  // same one the release's sed rewrites with `0,/^version:/`.
  const chart = (version, appVersion = version) => `apiVersion: v2
version: ${version}
appVersion: ${appVersion}
dependencies:
  - name: elasticsearch
    version: 19.10.9
`;

  function stub(files, { branchExists = true } = {}) {
    const asked = [];
    globalThis.fetch = async (url) => {
      if (url.includes('/branches/')) {
        return branchExists ? { ok: true, status: 200 } : { ok: false, status: 404, statusText: 'Not Found' };
      }
      const path = decodeURIComponent(url.split('/contents/')[1].split('?')[0]);
      asked.push(path);
      const body = files[path];
      return body === undefined ? { ok: false, status: 404, statusText: 'Not Found' } : { ok: true, status: 200, text: async () => body };
    };
    globalThis.chalk = { red: (s) => s, yellow: (s) => s };
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
    return asked;
  }

  afterEach(() => {
    globalThis.fetch = realFetch;
    globalThis.chalk = realChalk;
    process.exit = realExit;
  });

  it('passes when the chart already carries the version being released', async () => {
    const asked = stub({ 'helm/Chart.yaml': chart('4.13.0') });

    await assertChartMatchesVersion('4.13.0', 'master');

    assert.deepEqual(asked, ['helm/Chart.yaml']);
  });

  it('passes on a pre-release, qualifier included', async () => {
    stub({ 'helm/Chart.yaml': chart('4.13.0-alpha.1') });

    await assertChartMatchesVersion('4.13.0-alpha.1', 'master');
  });

  // The case the "have you removed the alpha versions?" prompt was reminding people about.
  it('refuses a leftover qualifier', async () => {
    stub({ 'helm/Chart.yaml': chart('4.13.0-alpha.5') });

    await assert.rejects(() => assertChartMatchesVersion('4.13.0', 'master'), { message: 'exit 1' });
  });

  it('refuses when appVersion drifted from version', async () => {
    stub({ 'helm/Chart.yaml': chart('4.13.0', '4.12.19') });

    await assert.rejects(() => assertChartMatchesVersion('4.13.0', 'master'), { message: 'exit 1' });
  });

  it("reads the line-anchored version, not a dependency's", async () => {
    stub({ 'helm/Chart.yaml': chart('4.13.0') });

    await assertChartMatchesVersion('4.13.0', 'master');
  });

  it('refuses a chart that carries no version at all', async () => {
    stub({ 'helm/Chart.yaml': 'apiVersion: v2\nname: apim\n' });

    await assert.rejects(() => assertChartMatchesVersion('4.13.0', 'master'), { message: 'exit 1' });
  });
});

describe('assertTagIsFree', () => {
  const realFetch = globalThis.fetch;
  const realChalk = globalThis.chalk;
  const realExit = process.exit;

  function stub(status) {
    const calls = [];
    globalThis.fetch = async (url) => {
      calls.push(url);
      return { ok: status === 200, status, statusText: `status ${status}` };
    };
    globalThis.chalk = { red: (s) => s, yellow: (s) => s };
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
    return calls;
  }

  afterEach(() => {
    globalThis.fetch = realFetch;
    globalThis.chalk = realChalk;
    process.exit = realExit;
  });

  // The distribution takes the bare version; only the core lane prefixes its tags.
  it('passes on a bare tag nobody has pushed', async () => {
    const calls = stub(404);

    await assertTagIsFree('4.13.0');

    assert.ok(calls[0].endsWith('/git/ref/tags/4.13.0'), calls[0]);
  });

  it('refuses a bare tag that already exists', async () => {
    stub(200);

    await assert.rejects(() => assertTagIsFree('4.13.0'), { message: 'exit 1' });
  });

  it('refuses rather than guess when GitHub does not answer', async () => {
    stub(500);

    await assert.rejects(() => assertTagIsFree('4.13.0'), { message: 'exit 1' });
  });
});

describe('assertPinIsReleasable', () => {
  const realFetch = globalThis.fetch;
  const realChalk = globalThis.chalk;
  const realExit = process.exit;

  const pom = (pin) => `<project><properties>
  <apim.core.version>${pin}</apim.core.version>
</properties></project>`;

  function stub(files) {
    globalThis.fetch = async (url) => {
      if (url.includes('/branches/')) {
        return { ok: true, status: 200 };
      }
      const path = decodeURIComponent(url.split('/contents/')[1].split('?')[0]);
      const body = files[path];
      return body === undefined ? { ok: false, status: 404, statusText: 'Not Found' } : { ok: true, status: 200, text: async () => body };
    };
    globalThis.chalk = { red: (s) => s, yellow: (s) => s };
    process.exit = (code) => {
      throw new Error(`exit ${code}`);
    };
  }

  afterEach(() => {
    globalThis.fetch = realFetch;
    globalThis.chalk = realChalk;
    process.exit = realExit;
  });

  it('passes on a released pin from the line being released', async () => {
    stub({ 'gravitee-apim-distribution/pom.xml': pom('4.13.1') });

    await assertPinIsReleasable('4.13.4', '4.13.x');
  });

  // The pin trails by patches on purpose: the distribution ships more often than the core.
  it('passes on a pin several patches behind', async () => {
    stub({ 'gravitee-apim-distribution/pom.xml': pom('4.13.0') });

    await assertPinIsReleasable('4.13.17', '4.13.x');
  });

  // A freshly cut branch pins a SNAPSHOT, which is exactly when this is most likely to be forgotten.
  it('refuses a SNAPSHOT pin', async () => {
    stub({ 'gravitee-apim-distribution/pom.xml': pom('4.13.0-SNAPSHOT') });

    await assert.rejects(() => assertPinIsReleasable('4.13.0', '4.13.x'), { message: 'exit 1' });
  });

  it('refuses a pin from another line', async () => {
    stub({ 'gravitee-apim-distribution/pom.xml': pom('4.12.19') });

    await assert.rejects(() => assertPinIsReleasable('4.13.0', '4.13.x'), { message: 'exit 1' });
  });

  it('accepts a qualified pin of the same line', async () => {
    stub({ 'gravitee-apim-distribution/pom.xml': pom('4.13.0-alpha.1') });

    await assertPinIsReleasable('4.13.0-alpha.2', '4.13.x');
  });

  it('refuses a pom that carries no pin at all', async () => {
    stub({ 'gravitee-apim-distribution/pom.xml': '<project/>' });

    await assert.rejects(() => assertPinIsReleasable('4.13.0', '4.13.x'), { message: 'exit 1' });
  });
});
