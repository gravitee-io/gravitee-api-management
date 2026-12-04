---
name: Observability Engine Ownership
layer: local
description: Who owns the observability engine shared by v4 APIs in Classic APIM and by Gamma, and what a change to it must carry
dirs: [gravitee-apim-rest-api, gravitee-apim-repository]
---

# Observability Engine Ownership

The analytics engine, the logs engine and the OpenTelemetry log repository serve two consumers: v4 APIs in the Classic Console and the Gamma observability module (`gravitee-gamma/gravitee-gamma-rest-api`, its OpenAPI spec and the dashboard templates of the Gamma modules). A change made for one consumer can break the other. For example, renaming a metric in the analytics definition, changing a query or result model, or changing an Elasticsearch aggregation breaks Gamma dashboards and logs, while the Console keeps working. This surface is owned by `@gravitee-io/observability` and `@gravitee-io/tech-lead`.

**Owned surface:**

| Area | Paths |
| --- | --- |
| Analytics engine | `io.gravitee.apim.core.analytics_engine`, `infra/domain_service/analytics_engine` and `infra/query_service/analytics_engine` in `gravitee-apim-rest-api` |
| Analytics vocabulary | `analytics/definition/` resources of `gravitee-apim-rest-api-service`: the APIs, metrics, measures, facets and filters every consumer refers to by name |
| Logs engine | `io.gravitee.apim.core.logs_engine` and `infra/domain_service/logs_engine` |
| Observability model | `io.gravitee.apim.core.observability` and `infra/domain_service/observability` |
| Repository | `io.gravitee.repository.analytics.engine`, `io.gravitee.repository.elasticsearch.v4.analytics.engine`, and every `otel` package of `gravitee-apim-repository` (API, Elasticsearch, no-op) |

CODEOWNERS requests the owning teams on these packages, in `main` and `test`. Any team may change them. Before opening the pull request:

1. Run the full test suite of `gravitee-gamma/gravitee-gamma-rest-api`, which consumes the engine, in addition to the modules you changed.
2. Add an **Observability engine impact** section to the PR description. It states what changes for the Classic Console and for Gamma, or `none` and why. A metric, facet or filter that is renamed or removed in the analytics definition is always named there, because Gamma dashboard templates refer to it by name.
