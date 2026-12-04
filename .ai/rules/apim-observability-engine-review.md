---
name: Observability Engine Ownership (review)
layer: local
description: What a reviewer reports when a change touches the observability engine shared by Classic APIM and Gamma
review-instructions: true
dirs: [gravitee-apim-rest-api, gravitee-apim-repository]
---

# Observability Engine Ownership

The observability engine shared by v4 APIs in Classic APIM and by Gamma is owned by `@gravitee-io/observability` and `@gravitee-io/tech-lead`. Owned files, in `main` and `test`:

- in `gravitee-apim-rest-api`: the `core/analytics_engine`, `core/logs_engine` and `core/observability` packages, their `infra/domain_service` counterparts, `infra/query_service/analytics_engine`, and the `analytics/definition/` resources;
- in `gravitee-apim-repository`: `repository/analytics/engine`, `elasticsearch/v4/analytics/engine`, and every `otel` package.

Report:

- **Blocker**: the diff renames or removes an API, metric, measure, facet or filter in `analytics/definition/`, and the PR description's **Observability engine impact** section does not name it. Gamma dashboard templates and the Gamma OpenAPI spec refer to these names, so such a rename or removal breaks them without failing any APIM test.
- **Improvement**: the diff changes another owned file, and the PR description has no **Observability engine impact** section saying what changes for the Classic Console and for Gamma.
