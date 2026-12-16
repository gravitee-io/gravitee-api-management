---
name: Gamma Observability (review)
layer: local
description: What a reviewer reports when a Gamma observability change (in scope of the E2E report, or under gravitee-gamma-rest-api) skips a step the rules require
review-instructions: true
dirs:
  - gravitee-gamma/gravitee-gamma-rest-api
  - gravitee-apim-rest-api/gravitee-apim-rest-api-service/src/main/resources/analytics/definition
  - gravitee-apim-repository/gravitee-apim-repository-elasticsearch
  - gravitee-apim-reporter/gravitee-apim-reporter-common/src/main/resources/freemarker
  - gravitee-apim-reporter/gravitee-apim-reporter-elasticsearch/src/main/resources/freemarker
---

# Gamma Observability

A PR is in scope of the E2E report when it adds or changes a filter, a facet, a metric, or the field one reads: in `StaticFilters`, `analytics-definition.yaml`, the Elasticsearch adapters that read it (`v4/analytics/engine`, `v4/log`, `v4/shared`), or the reporter's document templates or index mapping. This restates `.ai/rules/gamma-observability.md` § E2E report: change both together.

Report:

- **Blocker** — a PR in scope has no `## E2E report` in its body or in a comment, produced on the real gateway-to-Elasticsearch chain as `.ai/guides/gamma-observability-e2e.md` describes. Unit and repository tests do not replace it. A status list, a plan, or a table with a row that lacks its full `URI` (the guide's `<obs>` alias is allowed; an elided `…` path counts as missing), its `Expected`, its `Observed`, or a `Status` among `PASS`, `FAIL`, `BLOCKED` and `N/A` is not a report.
- **Blocker** — the report has a `FAIL` or `BLOCKED` row without an explanation or a ticket link, or an `N/A` row without the reason the scenario cannot apply; or, for any changed filter, facet or metric, leaves out one of the guide's minimum scenarios without an `N/A` row saying why it cannot apply, or leaves out an endpoint of the guide's table that the change reaches; or was run on a commit older than a later commit of the PR that changes an in-scope file.
- **Blocker** — a PR in scope of the E2E report, or touching `gravitee-gamma/gravitee-gamma-rest-api`, skips a step that an `AGENTS.md` rule applying to a touched path (the `AGENTS.md` of each touched directory and its parents) requires of this change, or breaks a constraint that rule sets on it: a test to add or run, sibling code to check, a gate or report to ship in the same PR, a section to put in the PR body. A rule that makes the step optional, or conditional on a case the PR is not in, does not apply. When a step leaves no trace in the diff, the PR body or CI (a local test run, a plan), ask the author for the evidence; without it, it stays a blocker. Review-instructions files keep their own severities. When you find one, check the PR against every rule and every `.github/instructions/` file that applies to its paths, not only the one that caught it: a skipped step rarely comes alone.
