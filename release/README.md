# Releasing APIM

The commands only **trigger** CircleCI: they read GitHub, check, ask once, then post a pipeline. Your local branch plays no part.

## Setup

```shell
nvm use && npm i -g zx && yarn install
echo "CIRCLECI_TOKEN=<your token>" > .env   # https://app.circleci.com/settings/user/tokens
```

## Commands

| I want to release | Command |
| --- | --- |
| the core and the distribution | `yarn prepare_core_and_distribution_release 4.13` |
| the core only | `yarn prepare_core_release 4.13` |
| the distribution only | `yarn prepare_distribution_release 4.13` |
| an alpha, beta or RC | the same commands with `--pre-release`, once the line is in one (see **Pre-release** below) |
| `4.12` and older | `yarn prepare_core_and_distribution_release 4.12` |
| an urgent fix | a patch, as above: hotfixes are temporarily suspended (see below) |

| I want to move a line | Command |
| --- | --- |
| into an alpha | `yarn prepare_pre_release 4.15` |
| on to a beta, or an RC | `yarn prepare_pre_release 4.15 --beta`, `--rc` |
| out of its pre-release, before its first final release | `yarn prepare_final_release 4.15` |

You name the **line** (`4.13` or `4.13.x`), never a version: the version is read from the poms of that branch and printed before the confirmation.

| Flag | Effect |
| --- | --- |
| `--dry-run` | Pushes disarmed: rehearses the commit, the tag and the bump. Spell it exactly, a near miss is refused. |
| `--pre-release` | Required for `-alpha.N`, `-beta.N`, `-rc.N`… Refused on a final version. |
| `--with-distribution` | `prepare_core_release` only; the combined command passes it. |
| `--beta`, `--rc` | `prepare_pre_release` only; an alpha without them. |

## What happens

```
command ─ checks ─ POST ─▶ prepare pipeline: commit X · tag · bump to next · push branch, then tag
                                                              │
                                         the tag push starts ─▶ release pipeline: publish
```

| Lane | Version from | Tag | Publishes | Then |
| --- | --- | --- | --- | --- |
| core | `pom.xml` | `core_4.13.19` | the Maven reactor | commits the pin `apim.core.version` on the branch (`[skip ci]`) |
| distribution | `gravitee-apim-distribution/pom.xml` | `4.13.14` | images, bundle, RPMs, Helm chart | — |
| core + distribution | both | both | both | after the pin, CI tags the distribution on the head of the branch |

- Next version: `4.13.1` → `4.13.2-SNAPSHOT`; `4.13.0-alpha.1` → `4.13.0-alpha.2-SNAPSHOT`.
- Combined: the request travels in the core tag, annotated `Then-Release: distribution`, since a tag pipeline receives no parameter. A dry run stops at the core.
- `latest` image tag: taken by a final release when nothing higher has been released. Never by a qualified version.
- Jira, final distribution releases only: the APIM version `4.13.14` is marked released and `4.13.15` created; tickets of `4.13.14` not closed are listed in the log and counted per type on Slack, in the thread of the release announcement, with a link to the search; never moved. The list comes out even when Jira refuses the write; the job then fails after it.

## Checks before anything is triggered

| Check | Core | Distribution |
| --- | --- | --- |
| the branch exists, the pom carries a version | ✓ | ✓ |
| a qualified version needs `--pre-release` | ✓ | ✓ |
| the tag does not exist yet | ✓ | ✓ |
| `helm/Chart.yaml` `version` and `appVersion` = the version | | ✓ |
| the pinned core is released and of the same line | | ✓ (skipped by the combined command: CI pins first) |
| the distribution pom has not moved since the core was tagged | | in CI, combined command only |

## Recipes

**New line** (after the code freeze, see [code-freeze/README.md](code-freeze/README.md)): it stays on `<revision>-SNAPSHOT` and pins a SNAPSHOT core, so the first release on it is a core release. `prepare_distribution_release <line> --dry-run` tells you whether it is ready.

**Pre-release**: `yarn prepare_pre_release 4.15` sets `-alpha.1` in each pom still on its `X.Y.0`, and moves what names their version with them: the chart, the portal spec, a pin still on a SNAPSHOT. It commits on a temporary checkout of `4.15.x`, shows the diff, asks, and pushes — from your machine, not CI, so only those allowed to bypass the branch protection can. `--dry-run` stops before the push. Then release with `--pre-release`: each release moves `.N` on by itself.

**Back to a final release**: `yarn prepare_final_release 4.15` clears the qualifier of both poms, the chart and the portal spec, the same way. Then release without `--pre-release`.

**Hotfixes are temporarily suspended** until [BX-394](https://gravitee.atlassian.net/browse/BX-394): NextGen only takes final versions, and a hotfix ships the distribution alone, so a fix in the core would not reach anyone. `prepare_hotfix`, and any release of a `-hotfix.N` version, are refused. Release a patch from the support line instead.

**A release that stopped halfway**: *Rerun from failed* also replays everything downstream, and no step is idempotent (Docker retag, uploads, chart). To replay one job only:

```shell
curl -X POST -H "Circle-Token: $CIRCLECI_TOKEN" \
  https://circleci.com/api/v2/workflow/<workflow-id>/rerun -d '{"jobs": ["<job-id>"]}'
```

**Helm changelog**: add the entry under `artifacthub.io/changes` in `helm/Chart.yaml` with the change itself, on `master` first. The release wipes the section.

See also [end-of-life/README.md](end-of-life/README.md).
