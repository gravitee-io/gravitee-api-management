---
name: Analytics engine on Elasticsearch
layer: local
dirs: [gravitee-apim-repository/gravitee-apim-repository-elasticsearch]
description: Signpost and test conventions for the v4 analytics engine adapters, which Gamma observability also consumes
---

# Analytics Engine on Elasticsearch

The `v4/analytics/engine` adapters also serve Gamma observability (`gravitee-gamma/gravitee-gamma-rest-api`): after changing them, run that module's tests too.

- Seed test data through `DatabaseHydrator` and the `src/test/resources/freemarker-v4-analytics/*.ftl` templates; a test reads them only with `reporters.elasticsearch.template_mapping.path=src/test/resources/freemarker-v4-analytics`.
- Take query JSON keys from `ElasticsearchDsl`, not string literals.
- A fix in one adapter family is checked in all of them: HTTP, Message, Native, AuthZ, EventMetrics.
- A change to the field a filter, facet or metric reads attaches an E2E report to the PR, produced as `.ai/guides/gamma-observability-e2e.md` (a repository-root path) describes.
