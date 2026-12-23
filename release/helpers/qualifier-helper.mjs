/**
 * Moves a line in or out of a pre-release, on the files that name its version: the two poms, the
 * Helm chart, the portal OpenAPI spec, and the core the distribution pins.
 *
 * Kept free of any I/O, so the rules can be tested on their own; the commands read and write the
 * files around it.
 */

/** In the order a line goes through them. */
export const PRE_RELEASE_KINDS = ['alpha', 'beta', 'rc'];

const PRE_RELEASE_QUALIFIER = /^-(alpha|beta|rc)\.(\d+)$/;

// <sha1 /> is self-closing when the qualifier is empty; the release jobs write the empty pair.
const SHA1 = /<sha1( *\/>|>([^<]*)<\/sha1>)/;
const REVISION = /<revision>([^<]*)<\/revision>/;
const PIN = /<apim\.core\.version>([^<]*)<\/apim\.core\.version>/;
// Only the first line-anchored occurrences: both names occur again under every chart dependency.
const CHART_VERSION = /^version:.*$/m;
const CHART_APP_VERSION = /^appVersion:.*$/m;
const PORTAL_VERSION = /version: ".*"/;

/**
 * The qualifier that starts a pre-release of `kind`.
 *
 * A line already in that kind is refused: each release moves the number on by itself, so setting it
 * again could only send the line back to `.1`. Going back to an earlier kind is refused too — an
 * alpha after an RC sorts below what has already been published.
 * @param {string} current the qualifier the pom carries, '' for a final version
 * @param {string} kind one of PRE_RELEASE_KINDS
 * @returns {string}
 */
export function nextPreReleaseQualifier(current, kind) {
  if (current === '') {
    return `-${kind}.1`;
  }
  const found = PRE_RELEASE_QUALIFIER.exec(current);
  if (!found) {
    throw new Error(`${current} is not a pre-release qualifier this command can move from.`);
  }
  const [, currentKind] = found;
  if (currentKind === kind) {
    throw new Error(`The line is already in ${current.slice(1)}: each release moves it to the next number on its own.`);
  }
  if (PRE_RELEASE_KINDS.indexOf(kind) < PRE_RELEASE_KINDS.indexOf(currentKind)) {
    throw new Error(`A ${kind} comes before ${current}, which the line has already reached.`);
  }
  return `-${kind}.1`;
}

function readPom(name, xml) {
  const revision = REVISION.exec(xml)?.[1];
  const sha1 = SHA1.exec(xml);
  if (!revision || !sha1) {
    throw new Error(`The ${name} pom carries no <revision> or no <sha1>: it is not an APIM pom.`);
  }
  return { revision, qualifier: sha1[2] ?? '' };
}

const writeQualifier = (xml, qualifier) => xml.replace(SHA1, `<sha1>${qualifier}</sha1>`);

/**
 * Writes the qualifier each pom gets — `null` leaves a pom as it is — and moves what follows them.
 *
 * The chart names the distribution's version, the portal spec the core's as a SNAPSHOT, which is what
 * the release jobs write after each release. A pin still on a SNAPSHOT follows the core the branch
 * publishes; a pin on a released core is a decision someone made, and stays.
 */
function apply(files, qualifiers) {
  const root = readPom('root', files.root);
  const distribution = readPom('distribution', files.distribution);
  const out = { ...files };
  const change = (pom, qualifier) =>
    qualifier === null ? null : { from: `${pom.revision}${pom.qualifier}`, to: `${pom.revision}${qualifier}` };

  const core = change(root, qualifiers.root);
  if (core) {
    out.root = writeQualifier(files.root, qualifiers.root);
    out.portal = files.portal.replace(PORTAL_VERSION, `version: "${core.to}-SNAPSHOT"`);
  }

  const dist = change(distribution, qualifiers.distribution);
  if (dist) {
    out.distribution = writeQualifier(files.distribution, qualifiers.distribution);
    out.chart = files.chart.replace(CHART_VERSION, `version: ${dist.to}`).replace(CHART_APP_VERSION, `appVersion: ${dist.to}`);
  }

  let pin = null;
  const pinned = PIN.exec(files.distribution)?.[1];
  if (core && pinned?.endsWith('-SNAPSHOT')) {
    pin = { from: pinned, to: `${core.to}-SNAPSHOT` };
    out.distribution = out.distribution.replace(PIN, `<apim.core.version>${pin.to}</apim.core.version>`);
  }

  return { files: out, core, distribution: dist, pin };
}

/**
 * Puts a line into a pre-release of `kind`.
 *
 * Only a pom still on its X.Y.0 takes one: past it, the minor has been released, and the 4.14 cycle
 * released its core long before its distribution — so one pom may be qualified while the other has
 * moved on.
 * @param {{root: string, distribution: string, chart: string, portal: string}} files their content
 * @param {string} kind one of PRE_RELEASE_KINDS
 */
export function preRelease(files, kind) {
  const root = readPom('root', files.root);
  const distribution = readPom('distribution', files.distribution);
  const opens = (pom) => pom.revision.endsWith('.0');

  if (!opens(root) && !opens(distribution)) {
    throw new Error(
      `Both poms are past their X.Y.0 (core ${root.revision}, distribution ${distribution.revision}): a pre-release only precedes the first release of a minor.`,
    );
  }
  return apply(files, {
    root: opens(root) ? nextPreReleaseQualifier(root.qualifier, kind) : null,
    distribution: opens(distribution) ? nextPreReleaseQualifier(distribution.qualifier, kind) : null,
  });
}

/**
 * Takes a line out of its pre-release, so the next release of each pom is the final X.Y.0.
 * @param {{root: string, distribution: string, chart: string, portal: string}} files their content
 */
export function finalRelease(files) {
  const root = readPom('root', files.root);
  const distribution = readPom('distribution', files.distribution);

  for (const pom of [root, distribution]) {
    if (pom.qualifier !== '' && !PRE_RELEASE_QUALIFIER.test(pom.qualifier)) {
      throw new Error(`${pom.revision}${pom.qualifier} is not a pre-release: a hotfix qualifier is not promoted to a final version.`);
    }
  }
  if (root.qualifier === '' && distribution.qualifier === '') {
    throw new Error(`The line is already final: core ${root.revision}, distribution ${distribution.revision}.`);
  }
  return apply(files, {
    root: root.qualifier === '' ? null : '',
    distribution: distribution.qualifier === '' ? null : '',
  });
}
