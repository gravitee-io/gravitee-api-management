import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import { finalRelease, nextPreReleaseQualifier, preRelease } from './qualifier-helper.mjs';

const pom = (revision, sha1, extra = '') => `<project>
  <properties>
    <revision>${revision}</revision>
    ${sha1 === '' ? '<sha1 />' : `<sha1>${sha1}</sha1>`}
    <changelist>-SNAPSHOT</changelist>
${extra}  </properties>
</project>`;

const distribution = (revision, sha1, pin) => pom(revision, sha1, `    <apim.core.version>${pin}</apim.core.version>\n`);

const chart = (version) => `apiVersion: v2
name: apim
version: ${version}
appVersion: ${version}
dependencies:
  - name: mongodb
    version: 13.18.5
`;

const portal = (version) => `openapi: 3.0.3
info:
    title: Gravitee.io Portal Rest API
    version: "${version}"
`;

const line = (rootRevision, rootSha1, distributionRevision, distributionSha1, pin, chartVersion, portalVersion) => ({
  root: pom(rootRevision, rootSha1),
  distribution: distribution(distributionRevision, distributionSha1, pin),
  chart: chart(chartVersion),
  portal: portal(portalVersion),
});

/** A line just cut by the code freeze: X.Y.0-SNAPSHOT everywhere, pinning its own SNAPSHOT core. */
const freshLine = () => line('4.15.0', '', '4.15.0', '', '4.15.0-SNAPSHOT', '4.15.0', '4.15.0-SNAPSHOT');

describe('nextPreReleaseQualifier', () => {
  it('starts a final version at .1 of the kind asked', () => {
    assert.equal(nextPreReleaseQualifier('', 'alpha'), '-alpha.1');
    assert.equal(nextPreReleaseQualifier('', 'rc'), '-rc.1');
  });

  it('moves to a later kind at .1', () => {
    assert.equal(nextPreReleaseQualifier('-alpha.4', 'beta'), '-beta.1');
    assert.equal(nextPreReleaseQualifier('-beta.2', 'rc'), '-rc.1');
  });

  it('refuses the kind already set, since each release already advances its number', () => {
    assert.throws(() => nextPreReleaseQualifier('-alpha.2', 'alpha'), /already.*alpha\.2/);
  });

  it('refuses to go back to an earlier kind', () => {
    assert.throws(() => nextPreReleaseQualifier('-rc.1', 'beta'), /before -rc\.1/);
  });

  it('refuses a qualifier it does not know, a hotfix among them', () => {
    assert.throws(() => nextPreReleaseQualifier('-hotfix.1', 'alpha'), /-hotfix\.1/);
  });
});

describe('preRelease', () => {
  it('qualifies both poms of a freshly cut line, and everything that names their version', () => {
    const { files, core, distribution: dist, pin } = preRelease(freshLine(), 'alpha');

    assert.deepEqual(core, { from: '4.15.0', to: '4.15.0-alpha.1' });
    assert.deepEqual(dist, { from: '4.15.0', to: '4.15.0-alpha.1' });
    assert.deepEqual(pin, { from: '4.15.0-SNAPSHOT', to: '4.15.0-alpha.1-SNAPSHOT' });
    assert.equal(files.root, pom('4.15.0', '-alpha.1'));
    assert.equal(files.distribution, distribution('4.15.0', '-alpha.1', '4.15.0-alpha.1-SNAPSHOT'));
    assert.equal(files.chart, chart('4.15.0-alpha.1'));
    assert.equal(files.portal, portal('4.15.0-alpha.1-SNAPSHOT'));
  });

  it('only moves the first version and appVersion of the chart, not those of its dependencies', () => {
    const { files } = preRelease(freshLine(), 'alpha');
    assert.match(files.chart, /^ {4}version: 13\.18\.5$/m);
  });

  it('leaves a core already released at X.Y.0, and the pin that names it', () => {
    const released = line('4.15.1', '', '4.15.0', '', '4.15.0', '4.15.0', '4.15.1-SNAPSHOT');
    const { files, core, distribution: dist, pin } = preRelease(released, 'beta');

    assert.equal(core, null);
    assert.deepEqual(dist, { from: '4.15.0', to: '4.15.0-beta.1' });
    assert.equal(pin, null);
    assert.equal(files.root, released.root);
    assert.equal(files.portal, released.portal);
    assert.equal(files.distribution, distribution('4.15.0', '-beta.1', '4.15.0'));
    assert.match(files.chart, /^version: 4\.15\.0-beta\.1$/m);
  });

  it('refuses a line both of whose poms are past X.Y.0', () => {
    const patched = line('4.15.3', '', '4.15.2', '', '4.15.2', '4.15.2', '4.15.3-SNAPSHOT');
    assert.throws(() => preRelease(patched, 'alpha'), /4\.15\.3.*4\.15\.2|past/);
  });

  it('refuses the kind already set', () => {
    const alpha = line('4.15.0', '-alpha.2', '4.15.0', '-alpha.2', '4.15.0-alpha.2-SNAPSHOT', '4.15.0-alpha.2', '4.15.0-alpha.2-SNAPSHOT');
    assert.throws(() => preRelease(alpha, 'alpha'), /already/);
  });

  it('refuses a pom whose sha1 it cannot find, rather than writing nothing', () => {
    const broken = { ...freshLine(), root: '<project><revision>4.15.0</revision></project>' };
    assert.throws(() => preRelease(broken, 'alpha'), /sha1/);
  });
});

describe('finalRelease', () => {
  it('clears the qualifier of both poms, and puts the chart and the portal spec back on the final version', () => {
    const alpha = line('4.15.0', '-alpha.3', '4.15.0', '-alpha.3', '4.15.0-alpha.3-SNAPSHOT', '4.15.0-alpha.3', '4.15.0-alpha.3-SNAPSHOT');
    const { files, core, distribution: dist, pin } = finalRelease(alpha);

    assert.deepEqual(core, { from: '4.15.0-alpha.3', to: '4.15.0' });
    assert.deepEqual(dist, { from: '4.15.0-alpha.3', to: '4.15.0' });
    assert.deepEqual(pin, { from: '4.15.0-alpha.3-SNAPSHOT', to: '4.15.0-SNAPSHOT' });
    assert.match(files.root, /<sha1><\/sha1>/);
    assert.equal(files.distribution, distribution('4.15.0', '', '4.15.0-SNAPSHOT').replace('<sha1 />', '<sha1></sha1>'));
    assert.equal(files.chart, chart('4.15.0'));
    assert.equal(files.portal, portal('4.15.0-SNAPSHOT'));
  });

  it('leaves a core already final, and a pin on a released core', () => {
    const coreReleased = line('4.15.1', '', '4.15.0', '-rc.2', '4.15.0', '4.15.0-rc.2', '4.15.1-SNAPSHOT');
    const { files, core, distribution: dist, pin } = finalRelease(coreReleased);

    assert.equal(core, null);
    assert.deepEqual(dist, { from: '4.15.0-rc.2', to: '4.15.0' });
    assert.equal(pin, null);
    assert.equal(files.root, coreReleased.root);
    assert.equal(files.portal, coreReleased.portal);
    assert.equal(files.chart, chart('4.15.0'));
  });

  it('refuses a line that is already final', () => {
    assert.throws(() => finalRelease(freshLine()), /already final/);
  });

  it('refuses a hotfix qualifier: it is not a pre-release to promote', () => {
    const hotfix = line('4.15.2', '-hotfix.1', '4.15.2', '-hotfix.1', '4.15.2', '4.15.2-hotfix.1', '4.15.2-hotfix.1-SNAPSHOT');
    assert.throws(() => finalRelease(hotfix), /hotfix/);
  });
});
