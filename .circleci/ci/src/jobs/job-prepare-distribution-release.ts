/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { Command, Config, Job, commands, reusable } from '../circleci-config';
import { BaseExecutor } from '../executors';
import { config } from '../config';
import { orbs } from '../orbs';
import { nextDevelopmentVersion, parse } from '../utils';
import { CircleCIEnvironment } from '../pipelines';

/** The UIs the distribution ships, each carrying the product version in its own `build.json`. */
const WEBUI_BUILD_FILES = [
  'gravitee-apim-console-webui/build.json',
  'gravitee-apim-portal-webui/build.json',
  'gravitee-apim-portal-webui-next/build.json',
  'gravitee-gamma/gravitee-gamma-control-plane-webui/build.json',
];

/** The core fixes come with a test in either module: the first runs the pinned core, the second the core of the branch. */
const INTEGRATION_TESTS = [
  'gravitee-apim-distribution/gravitee-apim-distribution-integration-tests',
  'gravitee-apim-gateway/gravitee-apim-gateway-integration-tests',
];

/**
 * Commits the distribution's release version, tags it, and reopens the branch on the next
 * development version. Publishing is not here: pushing the tag starts the lane that does it.
 *
 * The tag is bare — `4.13.0` — because the distribution carries the version users know. Only the
 * core lane prefixes its tags.
 */
export class PrepareDistributionReleaseJob {
  private static jobName = 'job-prepare-distribution-release';

  /**
   * @param afterCorePin set when the core release lane runs this, on the tag it was started by: the
   * release is then committed on the head of the branch, where the pin has just landed.
   */
  public static create(dynamicConfig: Config, environment: CircleCIEnvironment, { afterCorePin = false } = {}): Job {
    dynamicConfig.importOrb(orbs.keeper);

    const { version: nextVersion, qualifier: nextQualifier } = nextDevelopmentVersion(environment.graviteeioVersion);
    const tag = environment.graviteeioVersion;

    const steps: Command[] = [
      new commands.Checkout(),
      new commands.AddSSHKeys({ fingerprints: config.ssh.fingerprints }),
      new reusable.ReusedCommand(orbs.keeper.commands['env-export'], {
        'secret-url': config.secrets.gitUserName,
        'var-name': 'GIT_USER_NAME',
      }),
      new reusable.ReusedCommand(orbs.keeper.commands['env-export'], {
        'secret-url': config.secrets.gitUserEmail,
        'var-name': 'GIT_USER_EMAIL',
      }),
      new commands.Run({
        name: 'Git config',
        command: `git config --global user.name "\${GIT_USER_NAME}"
git config --global user.email "\${GIT_USER_EMAIL}"`,
      }),
      new commands.Run({
        name: `Tag ${tag} ${environment.isDryRun ? '- Dry Run' : ''}`,
        command: `${afterCorePin ? PrepareDistributionReleaseJob.moveToBranchHead(environment) : ''}${PrepareDistributionReleaseJob.checkPinnedCore(environment)}# The distribution's own pom, never the root's: the core releases under its own tag, and what
# this assembles is the pin, which a reviewed pull request advances.
sed -i "s#<changelist>.*</changelist>#<changelist></changelist>#" gravitee-apim-distribution/pom.xml

${WEBUI_BUILD_FILES.map((file) => `sed -i 's/"version": ".*"/"version": "${tag}"/' ${file}`).join('\n')}

git add --update
git commit -m "${tag}"
git tag ${tag}

sed -i "s#<revision>.*</revision>#<revision>${nextVersion}</revision>#" gravitee-apim-distribution/pom.xml
sed -i "s#<changelist>.*</changelist>#<changelist>-SNAPSHOT</changelist>#" gravitee-apim-distribution/pom.xml
# <sha1 /> is self-closing when the qualifier is empty, which the plain <sha1>.*</sha1> pattern
# never matches — the qualifier was silently kept on any pom already holding the empty form.
sed -i -E "s#<sha1( */>|>[^<]*</sha1>)#<sha1>${nextQualifier}</sha1>#" gravitee-apim-distribution/pom.xml

${WEBUI_BUILD_FILES.map((file) => `sed -i 's#"version": ".*"#"version": "${nextVersion}${nextQualifier}-SNAPSHOT"#' ${file}`).join('\n')}

# The chart ships with the distribution and carries the version to come, not a SNAPSHOT.
${PrepareDistributionReleaseJob.bumpChart(nextVersion, nextQualifier)}

git add --update
git commit -m 'chore: prepare next distribution version [skip ci]'

# The branch first: the reverse order publishes a version that sits on no branch, should the
# branch push then fail.
git push ${environment.isDryRun ? '--dry-run' : ''} origin ${environment.branch}
git push ${environment.isDryRun ? '--dry-run' : ''} origin ${tag}
`,
      }),
    ];
    return new Job(PrepareDistributionReleaseJob.jobName, BaseExecutor.create(), steps);
  }

  /**
   * The core release lane checked out its tag, behind the commits that reopened the branch and
   * pinned the core: committing on top of it would push a branch that lost them.
   *
   * The version was read from the tagged tree when the pipeline started. A distribution released
   * since then has moved the pom, and tagging it again would fail halfway, after the branch push.
   */
  private static moveToBranchHead(environment: CircleCIEnvironment): string {
    const { version, qualifier } = parse(environment.graviteeioVersion);
    const sha1 = qualifier.full === '' ? '<sha1( */>|></sha1>)' : `<sha1>-${qualifier.full}</sha1>`;
    return `git fetch origin ${environment.branch}
git checkout -B ${environment.branch} --no-track origin/${environment.branch}

if ! grep -q "<revision>${version.full}</revision>" gravitee-apim-distribution/pom.xml || ! grep -Eq "${sha1}" gravitee-apim-distribution/pom.xml; then
  echo "gravitee-apim-distribution/pom.xml on ${environment.branch} no longer carries ${environment.graviteeioVersion}."
  echo "The distribution has been released since the core was tagged. Release it with prepare_distribution_release."
  exit 1
fi

`;
  }

  /**
   * Refuses to release a distribution whose pinned core misses a fix the branch already carries.
   *
   * No integration test runs on a release, so nothing else would notice. A commit that changes both
   * the core and an integration test is taken as such a fix; the other core commits are listed only,
   * since releasing without the very latest core is a legitimate choice. The core is what the root
   * pom builds. `build.json` is left out: it carries the version of a UI, which ships from the branch.
   * So are the integration tests: a commit that only adds or moves some leaves nothing to release.
   *
   * Each commit is judged alone: a fix whose integration test lands in another commit is listed only.
   *
   * Checked here rather than by the release command: after a core release, a commit can land between
   * the core tag and this one.
   */
  private static checkPinnedCore(environment: CircleCIEnvironment): string {
    const { major, minor } = parse(environment.graviteeioVersion).version;
    return `PIN=$(sed -n 's:.*<apim.core.version>\\(.*\\)</apim.core.version>.*:\\1:p' gravitee-apim-distribution/pom.xml)
git fetch --no-tags origin "refs/tags/core_\${PIN}:refs/tags/core_\${PIN}"
CORE_MODULES=$(sed -n 's:.*<module>\\(.*\\)</module>.*:\\1:p' pom.xml | sort -u)
MISSING_FIXES=""
OTHER_COMMITS=""
for commit in $(git rev-list --no-merges --fixed-strings --invert-grep --grep='[skip ci]' "core_\${PIN}..HEAD" -- pom.xml \${CORE_MODULES} ':(exclude)*/build.json' ${INTEGRATION_TESTS.map((path) => `':(exclude)${path}'`).join(' ')}); do
  line="  $(git log -1 --format='%h %s' "\${commit}")"
  if [ -n "$(git show --name-only --format= "\${commit}" -- ${INTEGRATION_TESTS.join(' ')})" ]; then
    MISSING_FIXES="\${MISSING_FIXES}\${line}"$'\\n'
  else
    OTHER_COMMITS="\${OTHER_COMMITS}\${line}"$'\\n'
  fi
done
if [ -n "\${OTHER_COMMITS}" ]; then
  echo "Core commits this release does not ship, core \${PIN} being older:"
  printf '%s' "\${OTHER_COMMITS}"
fi
if [ -n "\${MISSING_FIXES}" ]; then
  echo "Core commits that came with an integration test, missing from core \${PIN}:"
  printf '%s' "\${MISSING_FIXES}"
${
  environment.allowOutdatedCore
    ? '  echo "Released without them, as asked with --allow-outdated-core."'
    : `  echo "Release the core first: yarn prepare_core_and_distribution_release ${major}.${minor}"
  echo "To release without them: yarn prepare_distribution_release ${major}.${minor} --allow-outdated-core"
  exit 1`
}
fi

`;
  }

  /**
   * Only the first line-anchored `version:` and `appVersion:` — both names occur again under every
   * dependency. The `artifacthub.io/changes` annotation is emptied for a final release only: a
   * pre-release accumulates its entries until the release that ships them.
   */
  private static bumpChart(nextVersion: string, nextQualifier: string): string {
    const sed = [
      `-e "0,/^version:/{s/version:.*/version: ${nextVersion}${nextQualifier}/}"`,
      `-e "0,/^appVersion:/{ s/appVersion.*/appVersion: ${nextVersion}${nextQualifier}/ }"`,
    ];
    if (!nextQualifier) {
      sed.push(`-e '/artifacthub.io\\/changes/,\${ s/|// }'`, `-e '/artifacthub.io\\/changes:/q0'`);
    }
    return `sed ${sed.join(' \\\n    ')} \\\n    -i helm/Chart.yaml`;
  }
}
